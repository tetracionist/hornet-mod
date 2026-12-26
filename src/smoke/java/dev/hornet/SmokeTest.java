package dev.hornet;

import com.mojang.authlib.GameProfile;
import dev.hornet.core.Skill;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Runs inside a real server on a flat world: plays through every skill and the friendship, logs one
 * "SMOKE ok/FAIL" line per check and "SMOKE RESULT PASSED/FAILED" at the end, then stops the server.
 */
public final class SmokeTest implements ModInitializer {
    /** Far from the world spawn, so nothing else keeps these chunks loaded. */
    private static final int X = 4096;
    private static final int Y = -60;
    private static final int Z = 4096;
    private static final Vec3 HOME = new Vec3(X + 0.5, Y, Z + 0.5);
    private static final String AREA = (X - 16) + " " + (Z - 16) + " " + (X + 31) + " " + (Z + 31);

    /** Polled once per tick until it returns true; fails once the limit has passed. */
    private record Step(String name, int limit, Runnable start, BooleanSupplier done) {
    }

    private final Queue<Step> steps = new ArrayDeque<>();
    private MinecraftServer server;
    private ServerLevel level;
    private Step current;
    private int waited;
    private int failures;

    private HornetBrain hornet;
    private LivingEntity foe;
    private double peak;
    private boolean damaged;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            level = started.overworld();
            run("tick sprint 3d");
            run("forceload add " + AREA);
            plan();
        });
        ServerTickEvents.END_SERVER_TICK.register(ticking -> {
            if (server == null) return;
            try {
                tick();
            } catch (Throwable t) {
                HornetMod.LOG.error("SMOKE FAIL {} threw", current == null ? "setup" : current.name, t);
                finish(false);
            }
        });
    }

    private void tick() {
        if (current == null) {
            current = steps.poll();
            if (current == null) {
                finish(failures == 0);
                return;
            }
            waited = 0;
            current.start.run();
        }
        if (hornet != null) peak = Math.max(peak, hornet.mob.getY() - Y);
        if (foe != null) damaged |= foe.getHealth() < foe.getMaxHealth() || !foe.isAlive();
        boolean ok = current.done.getAsBoolean();
        if (ok || ++waited > current.limit) {
            HornetMod.LOG.info("SMOKE {} {}", ok ? "ok  " : "FAIL", current.name);
            if (!ok) failures++;
            current = null;
        }
    }

    private void finish(boolean ok) {
        HornetMod.LOG.info("SMOKE RESULT {}", ok ? "PASSED" : "FAILED");
        server.halt(false);
        server = null;
    }

    private void plan() {
        step("the test area is loaded", 1200, () -> { }, () -> level.isPositionEntityTicking(BlockPos.containing(HOME)));
        step("her sounds exist in this version", 1, () -> { }, () -> {
            for (Sfx sfx : Sfx.values()) {
                if (BuiltInRegistries.SOUND_EVENT.containsKey(Compat.id("minecraft", sfx.id))) continue;
                HornetMod.LOG.error("SMOKE missing sound {}", sfx.id);
                return false;
            }
            return true;
        });

        attack(Skill.NEEDLE_SLASH, 2);
        attack(Skill.NEEDLE_STRIKE, 2);
        attack(Skill.DOWN_STRIKE, 2);
        attack(Skill.CLAWLINE, 7);
        attack(Skill.SILKSPEAR, 6);
        attack(Skill.THREAD_STORM, 3);
        attack(Skill.SHARPDART, 5);
        attack(Skill.RUNE_RAGE, 4);
        attack(Skill.PALE_NAILS, 8);
        skill(Skill.CROSS_STITCH, 3, () -> {
            boolean hurt = Compat.hurt(level, hornet.mob, level.damageSources().mobAttack(foe), 5);
            check(!hurt && hornet.mob.getHealth() == hornet.mob.getMaxHealth(), "the parry should cancel the hit");
        }, () -> damaged);
        skill(Skill.BIND, 0, () -> hornet.mob.setHealth(10), () -> hornet.mob.getHealth() > 30);
        skill(Skill.SWIFT_STEP, 7, () -> { }, () -> hornet.mob.getX() > X + 2.5);
        skill(Skill.SILK_SOAR, 0, () -> { }, () -> peak > 8);
        skill(Skill.FAYDOWN_CLOAK, 0, () -> { }, () -> peak > 2);
        // In free fall she would be on the ground long before the cast ends.
        skill(Skill.DRIFTERS_CLOAK, 0, () -> hornet.mob.setPos(X + 0.5, Y + 12, Z + 0.5),
                () -> hornet.mob.getY() > Y + 5 && hornet.mob.getHealth() == hornet.mob.getMaxHealth());
        skill(Skill.NEEDOLIN, 0, () -> { }, () -> true);

        step("cling_grip climbs a wall", 100, () -> {
            reset(0);
            run("fill " + (X + 2) + " -60 " + (Z - 2) + " " + (X + 2) + " -55 " + (Z + 2) + " minecraft:stone");
            foe = summon("minecraft:husk", 4, 6);
            hornet.mob.setPos(X + 1.4, Y, Z + 0.5);
            hornet.force(Skill.CLING_GRIP);
        }, () -> peak > 3);
        step("she kills a monster unaided", 600, () -> {
            run("fill " + (X + 2) + " -60 " + (Z - 2) + " " + (X + 2) + " -55 " + (Z + 2) + " minecraft:air");
            reset(8);
        }, () -> !foe.isAlive());

        Mob[] others = new Mob[2];
        after("golems and wolves leave her alone", 100, () -> {
            reset(0);
            others[0] = summon("minecraft:iron_golem", 3, 0);
            others[1] = summon("minecraft:wolf", -3, 0);
        }, () -> others[0].getTarget() == null && others[1].getTarget() == null
                && hornet.mob.getHealth() == hornet.mob.getMaxHealth());
        after("Peaceful does not remove her", 40, () -> run("difficulty peaceful"), () -> hornet.mob.isAlive());

        FakePlayer rude = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), "Rude"));
        FakePlayer kind = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), "Kind"));
        step("a bed ignores her but not a real monster", 1, () -> {
            run("difficulty normal");
            reset(0);
        }, () -> {
            // Compared with each other because the result type differs between Fabric API versions.
            var beds = EntitySleepEvents.ALLOW_NEARBY_MONSTERS.invoker();
            BlockPos bed = BlockPos.containing(HOME);
            var noOpinion = beds.allowNearbyMonsters(kind, bed, true);
            var alone = beds.allowNearbyMonsters(kind, bed, false);
            summon("minecraft:husk", 3, 0);
            var crowded = beds.allowNearbyMonsters(kind, bed, false);
            return alone != noOpinion && crowded == noOpinion;
        });

        int needed = HornetMod.config.silkToBefriend();
        step("attacking her makes her refuse silk", 1, () -> {
            reset(0);
            hold(rude, new ItemStack(Items.STRING, 64));
            check(Compat.hurt(level, hornet.mob, level.damageSources().playerAttack(rude), 1), "a stranger can hurt her");
        }, () -> click(rude) == InteractionResult.FAIL && silk(rude) == 64);
        step("a wild Hornet stays once she is given silk", 1, () -> {
            wild();
            hold(kind, new ItemStack(Items.STRING, 64));
            check(!hornet.mob.isPersistenceRequired(), "a wild Hornet should be able to wander off");
        }, () -> click(kind) == InteractionResult.SUCCESS && hornet.mob.isPersistenceRequired() && silk(kind) == 63);
        step("silk earns her friendship", 200, () -> { }, () -> {
            click(kind);
            click(kind); // a doubled packet must not cost a second string
            return hornet.bond().isFriend(kind.getUUID());
        });
        step("it took exactly " + needed + " string", 1, () -> { }, () -> silk(kind) == 64 - needed);
        step("a friend cannot hurt her, a stranger can", 1, () -> { }, () ->
                !Compat.hurt(level, hornet.mob, level.damageSources().playerAttack(kind), 1)
                        && Compat.hurt(level, hornet.mob, level.damageSources().playerAttack(rude), 1));
        step("an empty hand tells her to stay", 10, () -> hold(kind, ItemStack.EMPTY), () -> {
            if (!hornet.bond().staying()) click(kind);
            return hornet.bond().staying();
        });
        step("she unloads with her chunk", 2400, () -> run("forceload remove all"), () -> HornetMod.all().isEmpty());
        step("she remembers her friend after loading", 1200, () -> run("forceload add " + AREA), () ->
                HornetMod.all().stream().anyMatch(b -> b.bond().isFriend(kind.getUUID()) && b.bond().staying()));
    }

    // ---------------------------------------------------------------- helpers

    private void attack(Skill skill, double distance) {
        skill(skill, distance, () -> { }, () -> damaged);
    }

    /** Casts a skill with a still husk that far away (0 for none) and checks the result when the cast is over. */
    private void skill(Skill skill, double foeDistance, Runnable during, BooleanSupplier result) {
        step(skill.id(), skill.duration + 40, () -> {
            reset(foeDistance);
            hornet.force(skill);
            during.run();
        }, () -> hornet.casting() != skill && result.getAsBoolean());
    }

    /** Clears the area and puts a fresh, summoned Hornet at its centre. */
    private void reset(double foeDistance) {
        clear();
        check(HornetMod.spawn(level, HOME, true), "spawn");
        adopt();
        if (foeDistance > 0) foe = summon("minecraft:husk", foeDistance, 0);
    }

    /** Like {@link #reset} but with a Hornet that wandered in by herself. */
    private void wild() {
        clear();
        check(HornetMod.spawn(level, HOME, false), "spawn");
        adopt();
    }

    private void clear() {
        for (Mob mob : level.getEntitiesOfClass(Mob.class, AABB.ofSize(HOME, 160, 160, 160), e -> true)) mob.discard();
        foe = null;
        peak = 0;
        damaged = false;
    }

    private void adopt() {
        hornet = HornetMod.all().stream().filter(b -> b.mob.isAlive()).findFirst().orElseThrow();
        hornet.mob.setOnGround(true);
    }

    /** Summons a mob east of the centre. Monsters get no AI, so they stand still as targets. */
    private Mob summon(String type, double east, double up) {
        List<Mob> before = level.getEntitiesOfClass(Mob.class, AABB.ofSize(HOME, 160, 160, 160), e -> true);
        run("summon " + type + " " + (X + 0.5 + east) + " " + (Y + up) + " " + (Z + 0.5));
        Mob summoned = level.getEntitiesOfClass(Mob.class, AABB.ofSize(HOME, 160, 160, 160), e -> !before.contains(e))
                .stream().findFirst().orElseThrow(() -> new AssertionError("could not summon " + type));
        if (summoned instanceof Enemy) summoned.setNoAi(true);
        return summoned;
    }

    private InteractionResult click(FakePlayer player) {
        return UseEntityCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, hornet.mob, null);
    }

    private static void hold(FakePlayer player, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
    }

    private static int silk(FakePlayer player) {
        return player.getItemInHand(InteractionHand.MAIN_HAND).getCount();
    }

    private void run(String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    private void step(String name, int limit, Runnable start, BooleanSupplier done) {
        steps.add(new Step(name, limit, start, done));
    }

    /** A check that must hold after exactly this many ticks. */
    private void after(String name, int ticks, Runnable start, BooleanSupplier check) {
        steps.add(new Step(name, ticks, start, () -> waited >= ticks && check.getAsBoolean()));
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
