package dev.hornet;

import dev.hornet.core.Skill;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The fortress test's eyes and hands on the server side of the game it runs in. It prints one "FORTRESS"
 * line for everything that happens, with the tick it happened at. Every method is for the server thread.
 */
public final class FortressProbe {
    /**
     * What the player has to know each tick to walk and to turn round.
     *
     * @param foe the nearest monster that is after the player, close and in sight, or null
     * @param herFight where Hornet is fighting near the player, or null
     * @param herId her network id, or -1
     * @param targetId the network id of her target, or -1
     */
    public record View(BlockPos feet, Vec3 pos, Vec3 foe, Vec3 herFight, int herId, int targetId, boolean dead) {
    }

    private static final Logger LOG = LoggerFactory.getLogger("hornet");
    private static FortressRoute route;
    private static HornetBrain her;
    private static long tick;
    private static boolean started;
    private static boolean playerDead;
    private static boolean herDead;
    private static float playerTaken;
    private static float playerLowest = 20;
    private static float herTaken;
    private static int kills;
    private static int teleports;
    private static int underThreat;
    private static int withoutTarget;
    private static double farthest;
    private static Skill lastSkill;
    private static Vec3 lastPos;
    private static final Set<UUID> AFTER_PLAYER = new HashSet<>();
    private static final Set<UUID> TARGETED = new HashSet<>();

    private FortressProbe() {
    }

    /** Finds the fortress and a route through it. */
    public static boolean plan(MinecraftServer server, int length) {
        route = FortressRoute.find(server.getLevel(Level.NETHER), length);
        if (route == null) return false;
        say("route of " + route.length + " blocks from " + route.start.toShortString() + " to the blaze spawner at " + route.spawner.toShortString());
        return true;
    }

    /** Puts the player at the start in iron armour, and Hornet beside them. */
    public static void enter(MinecraftServer server, boolean withHornet) {
        for (String command : new String[] {"difficulty normal", "item replace entity @p armor.head with iron_helmet",
                "item replace entity @p armor.chest with iron_chestplate", "item replace entity @p armor.legs with iron_leggings",
                "item replace entity @p armor.feet with iron_boots"}) {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
        }
        ServerLevel nether = server.getLevel(Level.NETHER);
        Vec3 start = Vec3.atBottomCenterOf(route.start);
        player(server).teleportTo(nether, start.x, start.y, start.z, Set.of(), 0, 10, true);
        if (withHornet) HornetMod.spawn(nether, Vec3.atBottomCenterOf(route.besideStart()), true);
    }

    /** One gift of string from the player. Returns whether she is now their friend. */
    public static boolean giveSilk(MinecraftServer server) {
        ServerPlayer player = player(server);
        her = HornetMod.all().stream().filter(b -> b.mob.isAlive()).findFirst().orElse(null);
        if (her == null) return false;
        if (!her.bond().isFriend(player.getUUID())) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STRING, 8));
            her.interact(player);
        }
        return her.bond().isFriend(player.getUUID());
    }

    /** From here on everything counts. Returns whether the player can be hurt, without which the run would show nothing. */
    public static boolean begin(MinecraftServer server) {
        ServerPlayer player = player(server);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        player.removeAllEffects();
        player.setHealth(player.getMaxHealth());
        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, taken, blocked) -> damaged(victim, source, taken));
        ServerLivingEntityEvents.AFTER_DEATH.register(FortressProbe::died);
        started = true;
        return !player.isInvulnerable() && !player.getAbilities().invulnerable && player.gameMode.isSurvival();
    }

    public static BlockPos spawner() {
        return route.spawner;
    }

    public static BlockPos start() {
        return route.start;
    }

    public static List<BlockPos> path(BlockPos from, BlockPos to) {
        return route.path(from, to);
    }

    public static void note(String text) {
        say(tick + " " + text);
    }

    /** One tick of watching. */
    public static View watch(MinecraftServer server) {
        tick++;
        ServerPlayer player = player(server);
        boolean here = her != null && her.mob.isAlive();
        LivingEntity target = here ? her.target() : null;
        Vec3 foe = null;
        double foeDistance = 12;
        boolean threatened = false;
        if (!playerDead) {
            for (Mob mob : player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(48),
                    e -> e instanceof Enemy && !HornetMod.isHornet(e))) {
                double distance = mob.distanceTo(player);
                if (mob == target && TARGETED.add(mob.getUUID())) {
                    note(String.format(Locale.ROOT, "Hornet turns on %s, %.1f from her, %.1f from the player", name(mob), her.mob.distanceTo(mob), distance));
                }
                if (mob.getTarget() != player) continue;
                if (AFTER_PLAYER.add(mob.getUUID())) note(String.format(Locale.ROOT, "%s goes for the player from %.1f blocks", name(mob), distance));
                if (distance >= 20 || !mob.hasLineOfSight(player)) continue;
                threatened = true;
                if (distance < foeDistance) {
                    foeDistance = distance;
                    foe = mob.getBoundingBox().getCenter();
                }
            }
        }
        if (here) {
            double gap = her.mob.distanceTo(player);
            farthest = Math.max(farthest, gap);
            if (threatened) {
                underThreat++;
                if (target == null) withoutTarget++;
            }
            if (lastPos != null && lastPos.distanceTo(her.mob.position()) > 8) {
                teleports++;
                note("Hornet teleports to the player");
            }
            lastPos = her.mob.position();
            Skill skill = her.casting();
            if (skill != null && skill != lastSkill) note("Hornet uses " + skill.id());
            lastSkill = skill;
        }
        Vec3 fight = target != null && her.mob.distanceTo(player) < 18
                ? her.mob.position().lerp(target.position(), 0.3).add(0, 1, 0) : null;
        return new View(player.blockPosition(), player.position(), foe, fight, here ? her.mob.getId() : -1,
                target == null ? -1 : target.getId(), playerDead);
    }

    public static void report(String outcome) {
        say(String.format(Locale.ROOT, "SUMMARY %s after %d ticks; player took %.1f damage, lowest health %.1f", outcome, tick, playerTaken, playerLowest));
        if (her == null) return;
        say(String.format(Locale.ROOT, "SUMMARY Hornet %s, took %.1f damage, %d kills, %d teleports, at most %.1f blocks away; "
                + "without a target in %d of %d ticks under threat", herDead ? "died" : "lived", herTaken, kills, teleports, farthest, withoutTarget, underThreat));
    }

    private static void damaged(LivingEntity victim, DamageSource source, float taken) {
        if (!started) return;
        if (victim instanceof ServerPlayer player) {
            playerTaken += taken;
            playerLowest = Math.min(playerLowest, Math.max(0, player.getHealth()));
            note(String.format(Locale.ROOT, "PLAYER hit by %s, health %.1f", cause(source), player.getHealth()));
        } else if (HornetMod.isHornet(victim)) {
            herTaken += taken;
            note(String.format(Locale.ROOT, "HORNET hit by %s, health %.1f", cause(source), victim.getHealth()));
        }
    }

    private static void died(LivingEntity victim, DamageSource source) {
        if (victim instanceof ServerPlayer) {
            playerDead = true;
            playerLowest = 0;
            note("PLAYER killed by " + cause(source));
        } else if (HornetMod.isHornet(victim)) {
            herDead = true;
            note("HORNET killed by " + cause(source));
        } else if (source.getEntity() instanceof LivingEntity killer && HornetMod.isHornet(killer)) {
            kills++;
            note(name(victim) + " killed by HORNET");
        }
    }

    private static String cause(DamageSource source) {
        return source.getEntity() instanceof LivingEntity attacker ? name(attacker) : source.getMsgId();
    }

    private static String name(LivingEntity entity) {
        return HornetMod.isHornet(entity) ? "HORNET" : BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().get(0);
    }

    private static void say(String text) {
        LOG.info("FORTRESS {}", text);
    }
}
