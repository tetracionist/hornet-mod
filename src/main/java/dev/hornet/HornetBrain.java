package dev.hornet;

import dev.hornet.core.Bond;
import dev.hornet.core.Cooldowns;
import dev.hornet.core.Focus;
import dev.hornet.core.SilkSpool;
import dev.hornet.core.Situation;
import dev.hornet.core.Skill;
import dev.hornet.core.SkillPlanner;
import dev.hornet.core.Status;
import dev.hornet.core.StatusFeed;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Drives one Hornet: who she likes, who she fights, and how each {@link Skill} plays out. */
final class HornetBrain {
    private static final double SIGHT = 20;
    private static final int ANGER_TICKS = 600;
    private static final float SLASH = 6;
    /** Fights she cannot win: neither of these takes damage from her. */
    private static final Set<String> NEVER_FIGHTS = Set.of("wither", "ender_dragon");
    /** Monsters she leaves alone until they go for her or her friend, like the game's neutral mobs. */
    private static final Set<String> ONLY_IF_ATTACKED = Set.of("zombie_villager", "warden", "piglin", "piglin_brute");

    final Mob mob;
    private final SilkSpool spool;
    private final Cooldowns cooldowns = new Cooldowns();
    private Bond bond;
    private long now;

    private LivingEntity target;
    private final Focus focus = new Focus();
    private long nextLook;
    private long nextRescue;
    /** When she last knew a way to her friend on foot, or was busy with something else. */
    private long wayKnown;
    /** The player she is angry with, and until when. */
    private LivingEntity grudge;
    private long grudgeUntil;

    private UUID lastClicker;
    private long lastClick;
    private long lastHurtSound = -100;

    private Skill cast;
    private int castTick;
    private Vec3 castDir = Vec3.ZERO;
    private boolean parried;
    private final List<LivingEntity> struck = new ArrayList<>();
    private final List<Vec3> nails = new ArrayList<>();
    /** Her custom model, or null when she is shown as a skeleton in costume. */
    private final HornetModel model;
    private final StatusFeed statusFeed = new StatusFeed();

    HornetBrain(Mob mob) {
        this.mob = mob;
        HornetMod.Saved saved = mob.getAttachedOrThrow(HornetMod.SAVED);
        this.bond = saved.bond();
        this.spool = new SilkSpool(saved.silk());
        this.model = HornetMod.customLook ? new HornetModel(mob, HornetMod.rig) : null;
        HornetBody.dress(mob, model != null);
        // Replace the skeleton's own behaviour; its navigation and look control keep working.
        mob.removeAllGoals(goal -> true);
        mob.getNavigation().setCanFloat(true);
    }

    Bond bond() {
        return bond;
    }

    Skill casting() {
        return cast;
    }

    LivingEntity target() {
        return target;
    }

    int silk() {
        return spool.silk();
    }

    private ServerLevel level() {
        return (ServerLevel) mob.level();
    }

    private void save() {
        mob.setAttached(HornetMod.SAVED, new HornetMod.Saved(bond, spool.silk()));
    }

    // ---------------------------------------------------------------- friendship

    /**
     * Some versions send two packets for one click, so a repeat within two server ticks is swallowed.
     * Holding the button repeats every four ticks and still works.
     */
    InteractionResult interact(ServerPlayer player) {
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        boolean silk = held.is(Items.STRING);
        if (!silk && !(held.isEmpty() && bond.isFriend(player.getUUID()))) return InteractionResult.PASS;
        long tick = level().getServer().getTickCount();
        if (player.getUUID().equals(lastClicker) && tick - lastClick <= 2) return InteractionResult.SUCCESS;
        lastClicker = player.getUUID();
        lastClick = tick;
        if (silk) return offerSilk(player, held);

        // An empty hand toggles waiting, and also calls her off whatever she is fighting.
        bond = bond.withStaying(!bond.staying());
        save();
        target = null;
        mob.getNavigation().stop();
        tell(player, bond.staying() ? "Hornet will wait here." : "Hornet follows you.");
        return InteractionResult.SUCCESS;
    }

    private InteractionResult offerSilk(ServerPlayer player, ItemStack silk) {
        if (bond.friend().isPresent()) {
            if (!bond.isFriend(player.getUUID())) {
                tell(player, "Hornet already travels with another.");
                return InteractionResult.FAIL;
            }
            if (spool.silk() >= SilkSpool.MAX && mob.getHealth() >= mob.getMaxHealth()) return InteractionResult.FAIL;
            spool.gain(3);
            mob.heal(4);
        } else {
            if (player == grudge && now < grudgeUntil) {
                tell(player, "Hornet is in no mood for gifts.");
                return InteractionResult.FAIL;
            }
            int needed = HornetMod.config.silkToBefriend();
            bond = bond.offerSilk(player.getUUID(), needed);
            mob.setPersistenceRequired();
            if (bond.isFriend(player.getUUID())) {
                grudge = null;
                target = null;
                particles(ParticleTypes.HEART, chest(), 12, 0.5);
                tell(player, "Hornet trusts you. She will fight at your side.");
            } else {
                tell(player, "Hornet accepts the silk. (" + bond.trustOf(player.getUUID()) + "/" + needed + ")");
            }
        }
        if (!player.getAbilities().instabuild) silk.shrink(1);
        save();
        particles(ParticleTypes.HAPPY_VILLAGER, chest(), 6, 0.4);
        sound(Sfx.SILK, 1, 1.4f);
        return InteractionResult.SUCCESS;
    }

    private static void tell(ServerPlayer player, String text) {
        Compat.tell(player, Component.literal(text).withStyle(ChatFormatting.RED));
    }

    /** Her friend, if they are online and in this dimension. */
    private Player friend() {
        return bond.friend().map(id -> level().getPlayerByUUID(id)).orElse(null);
    }

    void died() {
        if (model != null) {
            model.collapse();
            sound(Sfx.DEATH, 1, 1.3f);
        }
        bond.friend().map(id -> level().getServer().getPlayerList().getPlayer(id)).ifPresent(friend ->
                friend.sendSystemMessage(Component.literal("Hornet has fallen.").withStyle(ChatFormatting.RED)));
    }

    // ---------------------------------------------------------------- damage

    /** Returns false to cancel the hit. */
    boolean allowDamage(DamageSource source) {
        boolean hurt = takes(source);
        // The game asks about every attempt, twenty times a second for a cactus, before it applies its own
        // pause between hits; so the sound keeps a pause of its own.
        if (hurt && model != null && now - lastHurtSound >= 10) {
            lastHurtSound = now;
            sound(Sfx.HURT, 1, 1.4f);
        }
        return hurt;
    }

    private boolean takes(DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;
        if (source.is(DamageTypeTags.IS_FALL)) return false;
        if (!(source.getEntity() instanceof LivingEntity attacker) || attacker == mob) return true;
        if (bond.isFriend(attacker.getUUID())) return false;
        if (cast == Skill.CROSS_STITCH && !parried) {
            parried = true;
            castTick = 0;
            struck.clear();
            struck.add(attacker);
            sound(Sfx.PARRY, 1, 1.6f);
            return false;
        }
        if (parried) return false;
        if (attacker instanceof Player player) {
            if (player.isCreative() || player.isSpectator()) return true;
            bond = bond.betray(player.getUUID());
            save();
            grudge = attacker;
            grudgeUntil = now + ANGER_TICKS;
        }
        // She answers whoever hits her, but not by turning her back on something that is attacking her friend.
        if (!NEVER_FIGHTS.contains(typeName(attacker)) && (attacker == grudge || !menaces(target))) turnTo(attacker);
        return true;
    }

    /** Whether she is in a fight with this mob or its owner. Creatures that are not monsters need that to attack her. */
    boolean isFighting(Mob other) {
        if (other == target) return true;
        LivingEntity owner = other instanceof OwnableEntity pet ? pet.getOwner() : null;
        return owner != null && (owner == target || owner == grudge);
    }

    /**
     * Whom her attacks may hit: her current target, and monsters that are hostile by nature or have turned
     * on her or her friend. Bystanders, her friend and her friend's pets are never harmed.
     */
    private boolean isFoe(LivingEntity e) {
        if (e == mob || !e.isAlive() || bond.isFriend(e.getUUID()) || HornetMod.isHornet(e)) return false;
        if (e instanceof Player player && (player.isCreative() || player.isSpectator())) return false;
        Player friend = friend();
        if (friend != null && e instanceof OwnableEntity pet && pet.getOwner() == friend) return false;
        return e == target || e instanceof Enemy && !NEVER_FIGHTS.contains(typeName(e)) && provoked(e);
    }

    /** True for ordinary monsters, and for neutral ones once they go for her or her friend. */
    private boolean provoked(LivingEntity e) {
        if (!(e instanceof NeutralMob) && !ONLY_IF_ATTACKED.contains(typeName(e))) return true;
        LivingEntity theirs = e instanceof Mob other ? other.getTarget() : null;
        return theirs != null && (theirs == mob || theirs == friend());
    }

    private static String typeName(LivingEntity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
    }

    private boolean hit(LivingEntity victim, float damage, double knock) {
        if (!isFoe(victim)) return false;
        if (victim instanceof Player) {
            damage /= 2; // and players keep the game's brief immunity after each hit
        } else {
            Compat.endInvulnerability(victim);
            // Credited before the blow, so that a kill with this very hit already counts as her friend's.
            Player friend = friend();
            if (friend != null) Compat.credit(victim, friend);
        }
        DamageSource source = level().damageSources().mobAttack(mob);
        if (!Compat.hurt(level(), victim, source, damage)) return false;
        if (victim == target) focus.landed(now);
        if (knock > 0) {
            Compat.knockback(victim, knock, mob.getX() - victim.getX(), mob.getZ() - victim.getZ(), source, damage);
        }
        return true;
    }

    private List<LivingEntity> foesWithin(Vec3 centre, double radius) {
        return level().getEntitiesOfClass(LivingEntity.class, AABB.ofSize(centre, radius * 2, radius * 2, radius * 2),
                e -> isFoe(e) && e.getBoundingBox().distanceToSqr(centre) <= radius * radius);
    }

    // ---------------------------------------------------------------- tick

    void tick() {
        now++;
        int before = spool.silk();
        spool.tick();
        if (now % 20 == 0) {
            upkeep();
            focus.forget(now);
        }
        if (mob.isInWater() && mob.getFluidHeight(FluidTags.WATER) > 0.4) mob.getJumpControl().jump();

        if (now % 5 == 0) rescue();
        if (cast == Skill.NEEDOLIN) {
            // Her song calms the monsters around; only an attack on her friend makes her break it off.
            pickTarget();
            if (!menaces(target)) target = null;
        }
        if (cast != null) {
            runCast();
        } else {
            pickTarget();
            if (target != null) fight();
            else rest();
            if (target != null) wayKnown = now;
        }
        if (model != null) model.tick(cast, castTick);
        // Drifter's Cloak: a long fall becomes a glide, unless she is diving on purpose.
        Vec3 v = mob.getDeltaMovement();
        boolean diving = cast == Skill.DOWN_STRIKE || cast == Skill.SHARPDART;
        if (!mob.onGround() && !diving && v.y < -0.18 && mob.fallDistance > 2) {
            push(new Vec3(v.x, -0.18, v.z));
            if (now % 4 == 0) particles(ParticleTypes.CLOUD, mob.position().add(0, 1.6, 0), 1, 0.2);
        }
        if (spool.silk() != before) save();
    }

    /** Once a second: undo what the game does to her behind the mod's back. */
    private void upkeep() {
        mob.removeAllGoals(goal -> true);
        HornetBody.dress(mob, model != null); // in case something stripped her invisibility or re-armed her
        if (model == null) HornetModel.partsOn(mob).forEach(Entity::discard); // left over from the other look
        if (mob.isPassenger()) mob.stopRiding(); // a boat or minecart that scooped her up
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.CHEST, EquipmentSlot.LEGS}) {
            ItemStack worn = mob.getItemBySlot(slot);
            if (worn.isDamaged()) worn.setDamageValue(0);
        }
    }

    private void pickTarget() {
        if (grudge != null && (now >= grudgeUntil || !grudge.isAlive())) {
            if (target == grudge) target = null;
            grudge = null;
        }
        if (target != null && (!isFoe(target) || target.level() != mob.level() || mob.distanceToSqr(target) > 32 * 32)) {
            target = null;
        }
        Player friend = bond.staying() ? null : friend();
        if (target != null && target != grudge) {
            if (friend != null && target instanceof Enemy && strayed(friend)) {
                target = null; // no chase is worth leaving her friend alone for
                if (mob.distanceTo(friend) > Focus.LEASH + 4 && friend.onGround()) teleportTo(friend);
            } else if (focus.hopeless(mob.distanceTo(target), now)) {
                focus.shun(target.getUUID(), menaces(target), now);
                target = null;
                if (friend != null) returnTo(friend);
            }
        }
        // Counted from her last look, not by the clock: in a busy fight she is rarely between two skills on a given tick.
        if (now < nextLook || target != null && (target == grudge || friend == null)) return;
        nextLook = now + 10;

        if (friend != null) {
            // Stand with her friend: against whatever hurt them, and against the monsters and players they attack.
            // Animals and villagers her friend hits are none of her business.
            boolean attacking = friend.tickCount - friend.getLastHurtMobTimestamp() < 200;
            LivingEntity victim = attacking ? friend.getLastHurtMob() : null;
            if (!(victim instanceof Enemy) && !(victim instanceof Player)) victim = null;
            for (LivingEntity e : new LivingEntity[] {friend.getLastHurtByMob(), victim}) {
                if (target != null || e == null || mob.distanceToSqr(e) > SIGHT * SIGHT
                        || NEVER_FIGHTS.contains(typeName(e)) || focus.shuns(e.getUUID(), now)
                        || e instanceof Enemy && friend.distanceTo(e) > Focus.LEASH) continue;
                target = e; // isFoe accepts her chosen target, so choose first and ask second
                if (isFoe(e)) focus.chosen(now);
                else target = null;
            }
        }
        LivingEntity best = target;
        Focus.Enemy bestSeen = target == null ? null : see(target, friend);
        AABB around = mob.getBoundingBox().inflate(SIGHT, 8, SIGHT);
        if (friend != null) around = around.minmax(friend.getBoundingBox().inflate(Focus.LEASH));
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, around, this::isFoe)) {
            if (e == target || focus.shuns(e.getUUID(), now)) continue;
            if (friend != null && e instanceof Enemy && friend.distanceTo(e) > Focus.LEASH) continue;
            Focus.Enemy seen = see(e, friend);
            if (!Focus.eligible(seen)) continue;
            // Only the way out of a fight she is already in needs a clear reason.
            if (best == null || best == target ? Focus.better(seen, bestSeen) : seen.pressesMoreThan(bestSeen)) {
                best = e;
                bestSeen = seen;
            }
        }
        if (best != target) turnTo(best);
    }

    private void turnTo(LivingEntity enemy) {
        if (enemy != target) focus.chosen(now);
        target = enemy;
    }

    private Focus.Enemy see(LivingEntity e, Player friend) {
        return new Focus.Enemy(mob.distanceTo(e), friend == null ? 0 : friend.distanceTo(e), menaces(e),
                friend != null && friend.getLastHurtByMob() == e, mob.hasLineOfSight(e));
    }

    /**
     * Whether this enemy is attacking the friend she is with: it is after them and close or in sight of
     * them, or has just hurt them.
     */
    private boolean menaces(LivingEntity e) {
        Player friend = e == null || bond.staying() ? null : friend();
        if (friend == null) return false;
        return friend.getLastHurtByMob() == e
                || e instanceof Mob other && other.getTarget() == friend
                && (friend.distanceTo(other) < Focus.CLOSING_IN || other.hasLineOfSight(friend));
    }

    /** Whether the fight with her target has led her, or the target, too far from her friend. */
    private boolean strayed(Player friend) {
        return mob.distanceTo(friend) > Focus.LEASH + 4 || friend.distanceTo(target) > Focus.LEASH + 4;
    }

    /** After a fruitless chase: back to her friend's side at once if she is far or cut off from them, say on another floor. */
    private void returnTo(Player friend) {
        if ((cutOff(friend) || mob.distanceTo(friend) > Focus.AT_HAND) && friend.onGround()) teleportTo(friend);
    }

    /** Her own leaps do not count: a difference in height matters only once she has landed. */
    private boolean cutOff(Player friend) {
        return mob.onGround() && Math.abs(friend.getY() - mob.getY()) > 2 || !mob.hasLineOfSight(friend);
    }

    /**
     * A monster within reach of her friend while she is far off or cut off from them: she drops everything,
     * a skill she is in the middle of too, and is at their side.
     */
    private void rescue() {
        Player friend = bond.staying() ? null : friend();
        // Not only while they stand on the ground: the very blows she is to save them from knock them off their feet.
        if (friend == null || now < nextRescue || friend.fallDistance > 3 || friend.getAbilities().flying) return;
        if (mob.distanceTo(friend) <= Focus.AT_HAND && !cutOff(friend)) return;
        level().getEntitiesOfClass(LivingEntity.class, friend.getBoundingBox().inflate(Focus.REACH),
                        e -> e instanceof Enemy && isFoe(e) && menaces(e)).stream()
                .min(Comparator.comparingDouble(friend::distanceToSqr)).ifPresent(attacker -> {
                    nextRescue = now + Focus.RESCUE_PAUSE;
                    end();
                    teleportTo(friend);
                    turnTo(attacker);
                });
    }

    private void teleportTo(Player friend) {
        mob.getNavigation().stop();
        mob.teleportTo(friend.getX(), friend.getY(), friend.getZ());
    }

    private void fight() {
        mob.setAggressive(true);
        mob.getLookControl().setLookAt(target, 60, 60);
        double distance = mob.distanceTo(target);
        boolean threatened = Compat.isSwinging(target) || target instanceof Creeper creeper && creeper.getSwellDir() > 0
                || target instanceof Mob other && other.getTarget() == mob;
        Situation s = new Situation(distance, target.getY() - mob.getY(), mob.onGround(), mob.horizontalCollision,
                mob.hasLineOfSight(target), threatened, foesWithin(mob.position(), 6).size(),
                mob.getHealth() / mob.getMaxHealth());
        SkillPlanner.choose(s, spool.silk(), k -> cooldowns.ready(k, now)).ifPresent(k -> {
            spool.spend(k.silkCost);
            begin(k);
        });
        if (cast == null && distance > 2.2 && now % 5 == 0) mob.getNavigation().moveTo(target, 1.4);
    }

    private void rest() {
        mob.setAggressive(false);
        Player friend = friend();
        if (friend == null) {
            if (bond.friend().isEmpty() && now % 160 == 0) {
                Vec3 to = mob.position().add(mob.getRandom().nextInt(17) - 8, 0, mob.getRandom().nextInt(17) - 8);
                mob.getNavigation().moveTo(to.x, to.y, to.z, 0.9);
            }
        } else if (!bond.staying()) {
            double d = mob.distanceTo(friend);
            if (d <= 5) wayKnown = now;
            if ((d > 24 || now - wayKnown > Focus.LOST) && friend.onGround()) {
                wayKnown = now;
                teleportTo(friend);
            } else if (d > 5 && now % 10 == 0) {
                mob.getNavigation().moveTo(friend, d > 10 ? 1.5 : 1.1);
                var path = mob.getNavigation().getPath();
                if (path != null && path.canReach()) wayKnown = now;
            } else if (d < 3) {
                mob.getNavigation().stop();
            }
        }
        // Out of a fight she gathers silk and binds her wounds.
        boolean wounded = mob.getHealth() < mob.getMaxHealth() * 0.6;
        if (wounded && now % 60 == 0) spool.gain(1);
        if (wounded && spool.spend(Skill.BIND.silkCost)) {
            begin(Skill.BIND);
        } else if (mob.onGround() && mob.getNavigation().isDone() && now % 200 == 0
                && cooldowns.ready(Skill.NEEDOLIN, now)) {
            begin(Skill.NEEDOLIN);
        }
    }

    // ---------------------------------------------------------------- skills

    /** Used by /hornet skill: ignores silk and cooldowns. */
    void force(Skill skill) {
        if (skill == Skill.NEEDOLIN) {
            target = null;
        } else if (target == null) {
            turnTo(foesWithin(mob.position(), 16).stream()
                    .min(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null));
        }
        begin(skill);
    }

    private void begin(Skill skill) {
        cast = skill;
        castTick = 0;
        parried = false;
        struck.clear();
        nails.clear();
        castDir = target != null ? target.getBoundingBox().getCenter().subtract(chest()).normalize()
                : mob.getLookAngle();
        cooldowns.start(skill, now);
        mob.getNavigation().stop();
    }

    private void end() {
        cast = null;
        parried = false;
    }

    private void runCast() {
        int t = castTick++;
        Skill skill = cast;
        if (target != null && !target.isAlive()) target = null;
        if (target != null) mob.getLookControl().setLookAt(target, 60, 60);
        switch (skill) {
            case NEEDLE_SLASH -> {
                if (t == 0) slash(3, SLASH, 0.4);
            }
            case NEEDLE_STRIKE -> needleStrike(t);
            case DOWN_STRIKE -> downStrike(t);
            case SWIFT_STEP -> {
                push(flat(castDir).scale(0.9).add(0, mob.getDeltaMovement().y, 0));
                particles(ParticleTypes.CLOUD, mob.position().add(0, 0.3, 0), 2, 0.1);
                if (t == 0) sound(Sfx.CLOAK, 1, 1.6f);
            }
            case CLING_GRIP -> {
                if (!mob.horizontalCollision && t > 2) {
                    push(flat(castDir).scale(0.35).add(0, 0.25, 0));
                    end();
                } else {
                    push(flat(castDir).scale(0.15).add(0, 0.38, 0));
                }
            }
            case DRIFTERS_CLOAK -> {
                if (t == 0 && mob.onGround()) push(new Vec3(0, 0.9, 0));
                Vec3 v = mob.getDeltaMovement();
                if (v.y < -0.08) push(new Vec3(v.x, -0.08, v.z));
                particles(ParticleTypes.CLOUD, mob.position().add(0, 1.6, 0), 1, 0.3);
                if (t > 5 && mob.onGround()) end();
            }
            case FAYDOWN_CLOAK -> {
                if (t == 0 || t == 8) {
                    push(flat(castDir).scale(0.35).add(0, 0.75, 0));
                    particles(ParticleTypes.CLOUD, mob.position(), 10, 0.3);
                    sound(Sfx.CLOAK, 1, 1.2f);
                }
            }
            case CLAWLINE -> clawline(t);
            case SILK_SOAR -> {
                if (t < 10) {
                    push(Vec3.ZERO);
                    particles(ParticleTypes.END_ROD, mob.position(), 4, 0.4);
                } else if (t < 22) {
                    if (t == 10) sound(Sfx.SOAR, 1, 1.2f);
                    push(new Vec3(0, 1.3, 0));
                    line(mob.position(), mob.position().add(0, -2, 0), ParticleTypes.END_ROD);
                } else {
                    push(flat(castDir).scale(0.5).add(0, 0.1, 0));
                }
            }
            case SILKSPEAR -> {
                if (t == 4) {
                    Vec3 from = chest();
                    Vec3 to = from.add(castDir.scale(9));
                    line(from, to, ParticleTypes.END_ROD);
                    sound(Sfx.THROW, 1, 1.4f);
                    swing();
                    for (LivingEntity e : foesAlong(from, to, 0.7)) hit(e, 14, 0.8);
                }
            }
            case THREAD_STORM -> {
                push(new Vec3(0, Math.min(0, mob.getDeltaMovement().y), 0));
                ring(chest(), 4, t);
                if (t % 5 == 0) {
                    sound(Sfx.SLASH, 1, 1.5f);
                    for (LivingEntity e : foesWithin(chest(), 4)) hit(e, 4, 0);
                }
            }
            case CROSS_STITCH -> crossStitch(t);
            case SHARPDART -> {
                push(castDir.scale(1.2));
                particles(ParticleTypes.END_ROD, chest(), 4, 0.1);
                if (t == 0) sound(Sfx.THROW, 1, 1.8f);
                for (LivingEntity e : foesWithin(chest(), 1.8)) {
                    if (!struck.contains(e) && struck.add(e)) hit(e, 11, 0.3);
                }
                if (t == skill.duration - 1) push(mob.getDeltaMovement().scale(0.2));
            }
            case RUNE_RAGE -> runeRage(t);
            case PALE_NAILS -> paleNails(t);
            case BIND -> {
                push(new Vec3(0, Math.min(0, mob.getDeltaMovement().y), 0));
                ring(chest(), 1.2, t);
                if (t == 0) sound(Sfx.SILK, 1, 0.8f);
                if (t == 16) {
                    mob.heal(mob.getMaxHealth() * 0.4f);
                    particles(ParticleTypes.HEART, chest(), 6, 0.5);
                    sound(Sfx.MEND, 0.6f, 1.8f);
                }
            }
            case NEEDOLIN -> needolin(t);
        }
        if (cast == skill && castTick >= skill.duration && !parried) end();
    }

    private void slash(double reach, float damage, double knock) {
        swing();
        sound(Sfx.SLASH, 1, 1.2f);
        particles(ParticleTypes.SWEEP_ATTACK, chest().add(castDir.scale(1.2)), 1, 0);
        boolean landed = false;
        for (LivingEntity e : foesWithin(chest(), reach)) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(chest()).normalize();
            if (to.dot(castDir) > 0.3) landed |= hit(e, damage, knock);
        }
        if (landed) spool.gain(1);
    }

    private void needleStrike(int t) {
        push(new Vec3(0, Math.min(0, mob.getDeltaMovement().y), 0));
        if (t < 14) {
            particles(ParticleTypes.CRIT, chest(), 3, 0.5);
        } else if (t == 14) {
            if (target != null) castDir = target.getBoundingBox().getCenter().subtract(chest()).normalize();
            slash(4, SLASH * 2.5f, 1);
            sound(Sfx.CRIT, 1, 0.8f);
        }
    }

    /** Leap, dive on the enemy, bounce off it, and dive again until she misses. */
    private void downStrike(int t) {
        if (t == 0) push(flat(castDir).scale(0.15).add(0, 0.75, 0));
        if (t < 7) return;
        if (mob.onGround()) {
            end();
            return;
        }
        if (mob.getDeltaMovement().y > 0.1) return;
        Vec3 aim = target == null ? Vec3.ZERO : flat(target.position().subtract(mob.position())).scale(0.3);
        push(new Vec3(aim.x, -0.8, aim.z));
        particles(ParticleTypes.CRIT, mob.position(), 2, 0.1);
        for (LivingEntity e : foesWithin(mob.position(), 1.2)) {
            if (hit(e, SLASH, 0)) {
                spool.gain(1);
                swing();
                sound(Sfx.STRIKE, 1, 1.5f);
                push(new Vec3(0, 0.6, 0));
                return;
            }
        }
    }

    /** Throws a line to the enemy and reels herself in. Without an enemy it is a plain lunge. */
    private void clawline(int t) {
        if (target == null) {
            if (t == 0) line(chest(), chest().add(castDir.scale(8)), ParticleTypes.CRIT);
            push(castDir.scale(0.8));
            if (t > 8) end();
            return;
        }
        Vec3 to = target.getBoundingBox().getCenter().subtract(chest());
        line(chest(), target.getBoundingBox().getCenter(), ParticleTypes.CRIT);
        if (t == 0) sound(Sfx.LINE, 1, 0.8f);
        if (t < 3) return;
        if (to.length() < 2) {
            if (hit(target, SLASH, 0.2)) spool.gain(1);
            push(new Vec3(0, 0.45, 0));
            end();
        } else {
            push(to.normalize().scale(1.2));
        }
    }

    /** A guard stance; if she is struck during it she cancels the hit and cuts back. */
    private void crossStitch(int t) {
        push(new Vec3(0, Math.min(0, mob.getDeltaMovement().y), 0));
        if (!parried) {
            particles(ParticleTypes.ENCHANTED_HIT, chest(), 2, 0.4);
            return;
        }
        if (t == 2) {
            List<LivingEntity> victims = foesWithin(chest(), 5);
            for (LivingEntity e : struck) if (!victims.contains(e)) victims.add(e);
            for (LivingEntity e : victims) {
                Vec3 c = e.getBoundingBox().getCenter();
                line(c.add(-1.5, 1.5, -1.5), c.add(1.5, -1.5, 1.5), ParticleTypes.END_ROD);
                line(c.add(1.5, 1.5, 1.5), c.add(-1.5, -1.5, -1.5), ParticleTypes.END_ROD);
                hit(e, 18, 0.6);
            }
            sound(Sfx.CRIT, 1, 1.4f);
        }
        if (t >= 8) end();
    }

    private void runeRage(int t) {
        push(new Vec3(0, Math.min(0, mob.getDeltaMovement().y), 0));
        if (t < 8) {
            ring(chest(), 1.5, t);
            return;
        }
        if ((t - 8) % 3 != 0) return;
        // Mix aimed and scattered bursts, so a crowd is covered without every rune landing.
        var random = mob.getRandom();
        List<LivingEntity> foes = foesWithin(chest(), 7);
        Vec3 at = !foes.isEmpty() && random.nextInt(3) > 0
                ? foes.get(random.nextInt(foes.size())).getBoundingBox().getCenter()
                : chest().add(random.nextGaussian() * 3, random.nextDouble(), random.nextGaussian() * 3);
        particles(ParticleTypes.EXPLOSION, at, 1, 0);
        particles(ParticleTypes.END_ROD, at, 12, 0.6);
        sound(Sfx.RUNE, 1.2f, 0.7f);
        for (LivingEntity e : foesWithin(at, 2)) hit(e, 7, 0.2);
    }

    /** Three blades hang beside her, then home in one after another. */
    private void paleNails(int t) {
        if (t == 0) {
            for (int i = -1; i <= 1; i++) nails.add(chest().add(i * 0.9, i == 0 ? 1.5 : 1, 0));
            sound(Sfx.NAIL, 1.2f, 1.5f);
        }
        boolean flying = false;
        for (int i = 0; i < nails.size(); i++) {
            Vec3 nail = nails.get(i);
            if (nail == null) continue;
            flying = true;
            if (t >= 12 + i * 6) {
                LivingEntity prey = target != null ? target : foesWithin(nail, 12).stream().findFirst().orElse(null);
                Vec3 step = prey == null ? castDir : prey.getBoundingBox().getCenter().subtract(nail);
                nail = nail.add(step.length() > 0.9 ? step.normalize().scale(0.9) : step);
                List<LivingEntity> hits = foesWithin(nail, 0.6);
                if (!hits.isEmpty()) {
                    hit(hits.get(0), 7, 0.2);
                    particles(ParticleTypes.ENCHANTED_HIT, nail, 10, 0.2);
                    nails.set(i, null);
                    continue;
                }
                nails.set(i, nail);
            }
            line(nail, nail.add(castDir.scale(0.6)), ParticleTypes.END_ROD);
        }
        if (!flying) end();
    }

    /** Her song: monsters nearby lose interest in their prey and her friend is slowly mended. */
    private void needolin(int t) {
        if (target != null && t > 0) {
            end();
            return;
        }
        if (t % 8 != 0) return;
        float[] scale = {0.707f, 0.841f, 0.944f, 1.06f, 1.26f, 1.41f};
        sound(Sfx.NOTE, 1, scale[mob.getRandom().nextInt(scale.length)]);
        particles(ParticleTypes.NOTE, chest().add(0, 0.8, 0), 1, 0.3);
        if (t != 40) return;
        for (LivingEntity e : foesWithin(chest(), 10)) if (e instanceof Mob other) other.setTarget(null);
        Player friend = friend();
        if (friend != null && mob.distanceTo(friend) < 10) {
            friend.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 0));
        }
    }

    // ---------------------------------------------------------------- helpers

    private void swing() {
        Compat.swing(mob);
        if (model != null) model.slash();
    }

    /** What her friend's display would show right now. */
    Status status() {
        return new Status(mob.getHealth(), mob.getMaxHealth(), spool.silk(), SilkSpool.MAX, bond.staying());
    }

    /**
     * Every server tick, also while she stands in a chunk that is not being ticked: tells her friend's game
     * how she is, if her friend is near and that game has the client mod.
     */
    void feedStatus(long tick) {
        if (!mob.isAlive() || !(friend() instanceof ServerPlayer friend)
                || mob.distanceToSqr(friend) > StatusFeed.RANGE * StatusFeed.RANGE
                || !ServerPlayNetworking.canSend(friend, StatusPayload.TYPE)) {
            statusFeed.reset();
            return;
        }
        Status now = status();
        if (statusFeed.due(now, tick)) ServerPlayNetworking.send(friend, new StatusPayload(mob.getId(), now));
    }

    /** She is gone for good, as opposed to unloaded with her chunk: her model must not stay behind. */
    void removed() {
        if (model != null) model.discardLater();
    }

    private Vec3 chest() {
        return mob.position().add(0, mob.getBbHeight() * 0.6, 0);
    }

    private static Vec3 flat(Vec3 v) {
        return new Vec3(v.x, 0, v.z).normalize();
    }

    /** Fall damage is cancelled in {@link #allowDamage}, so her leaps need no other protection. */
    private void push(Vec3 velocity) {
        mob.setDeltaMovement(velocity);
        Compat.syncVelocity(mob);
    }

    private List<LivingEntity> foesAlong(Vec3 from, Vec3 to, double width) {
        return level().getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(width + 1),
                e -> isFoe(e) && (e.getBoundingBox().inflate(width).contains(from)
                        || e.getBoundingBox().inflate(width).clip(from, to).isPresent()));
    }

    private void particles(ParticleOptions type, Vec3 at, int count, double spread) {
        level().sendParticles(type, at.x, at.y, at.z, count, spread, spread, spread, 0);
    }

    private void line(Vec3 from, Vec3 to, ParticleOptions type) {
        Vec3 d = to.subtract(from);
        int n = Math.max(1, (int) (d.length() * 3));
        for (int i = 0; i <= n; i++) particles(type, from.add(d.scale(i / (double) n)), 1, 0);
    }

    private void ring(Vec3 centre, double radius, int phase) {
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 + phase * 0.35;
            particles(ParticleTypes.END_ROD, centre.add(Math.cos(a) * radius, Math.sin(a * 2) * 0.5,
                    Math.sin(a) * radius), 1, 0);
        }
    }

    private void sound(Sfx sfx, float volume, float pitch) {
        SoundEvent event = SoundEvent.createVariableRangeEvent(Compat.id("minecraft", sfx.id));
        level().playSound(null, mob.getX(), mob.getY(), mob.getZ(), event, SoundSource.NEUTRAL, volume, pitch);
    }
}
