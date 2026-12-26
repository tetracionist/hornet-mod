package dev.hornet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.hornet.core.Bond;
import dev.hornet.core.SilkSpool;
import dev.hornet.core.Skill;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hornet is a vanilla wither skeleton carrying a saved {@link Saved} attachment. Nothing is added to the
 * game's registries, so unmodified clients can join; everything she does is driven by {@link HornetBrain}.
 */
public final class HornetMod implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("hornet");

    /** What is stored with the entity: who she trusts and how much silk she has. */
    public record Saved(Bond bond, int silk) {
        static final Codec<Bond> BOND = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.optionalFieldOf("friend").forGetter(Bond::friend),
                Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.INT).optionalFieldOf("trust", Map.of())
                        .forGetter(Bond::trust),
                Codec.BOOL.optionalFieldOf("staying", false).forGetter(Bond::staying)).apply(i, Bond::new));
        static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
                BOND.fieldOf("bond").forGetter(Saved::bond),
                Codec.INT.fieldOf("silk").forGetter(Saved::silk)).apply(i, Saved::new));
    }

    public static final AttachmentType<Saved> SAVED =
            AttachmentRegistry.createPersistent(Compat.id("hornet", "hornet"), Saved.CODEC);

    static HornetConfig config;
    /** Every loaded Hornet. Concurrent because world generation threads also ask {@link #isKept}. */
    private static final Map<UUID, HornetBrain> BRAINS = new ConcurrentHashMap<>();

    @Override
    public void onInitialize() {
        config = HornetConfig.load(FabricLoader.getInstance().getConfigDir().resolve("hornet.properties"));

        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mob mob && mob.hasAttached(SAVED)) BRAINS.put(mob.getUUID(), new HornetBrain(mob));
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) ->
                BRAINS.computeIfPresent(entity.getUUID(), (id, brain) -> brain.mob == entity ? null : brain));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> BRAINS.clear());
        ServerTickEvents.END_SERVER_TICK.register(HornetMod::tick);

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            HornetBrain brain = BRAINS.get(victim.getUUID());
            return brain == null || brain.allowDamage(source);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> {
            HornetBrain brain = BRAINS.get(victim.getUUID());
            if (brain != null) brain.died();
        });

        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer clicker) || player.isSpectator()) {
                return InteractionResult.PASS;
            }
            HornetBrain brain = BRAINS.get(entity.getUUID());
            return brain == null ? InteractionResult.PASS : brain.interact(clicker);
        });

        // Beds refuse to work with monsters nearby. Allow it when the only "monsters" there are Hornets.
        Compat.allowSleepWhen((player, bed) -> {
            if (BRAINS.isEmpty()) return false;
            Vec3 at = Vec3.atBottomCenterOf(bed);
            AABB reach = new AABB(at.x - 8, at.y - 5, at.z - 8, at.x + 8, at.y + 5, at.z + 8);
            return player.level().getEntitiesOfClass(Monster.class, reach,
                    monster -> !isHornet(monster) && Compat.preventsRest(monster, player)).isEmpty();
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> {
            // One literal per skill: tab completion for free, and no argument types, which differ by version.
            var skills = Commands.literal("skill");
            for (Skill skill : Skill.values()) {
                skills.then(Commands.literal(skill.id()).executes(c -> castNearest(c.getSource(), skill)));
            }
            dispatcher.register(Commands.literal("hornet").requires(Compat.operatorsOnly())
                    .then(Commands.literal("summon").executes(c -> summon(c.getSource())))
                    .then(skills));
        });
    }

    private static int summon(CommandSourceStack source) {
        if (!spawn(source.getLevel(), source.getPosition(), true)) {
            source.sendFailure(Component.literal("Hornet could not be summoned here."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Hornet has arrived."), true);
        return 1;
    }

    private static int castNearest(CommandSourceStack source, Skill skill) {
        HornetBrain nearest = null;
        for (HornetBrain brain : BRAINS.values()) {
            if (brain.mob.level() != source.getLevel()) continue;
            if (nearest == null || brain.mob.distanceToSqr(source.getPosition())
                    < nearest.mob.distanceToSqr(source.getPosition())) {
                nearest = brain;
            }
        }
        if (nearest == null) {
            source.sendFailure(Component.literal("There is no Hornet loaded in this dimension."));
            return 0;
        }
        nearest.force(skill);
        source.sendSuccess(() -> Component.literal("Hornet uses " + skill.id() + "."), false);
        return 1;
    }

    /**
     * @param kept whether she stays for good. A Hornet that wandered in by herself leaves again like any
     *             monster until someone gives her silk.
     */
    static boolean spawn(ServerLevel level, Vec3 pos, boolean kept) {
        Mob mob = HornetBody.create(level);
        if (mob == null) return false;
        mob.setPos(pos.x, pos.y, pos.z);
        HornetBody.dress(mob);
        if (kept) mob.setPersistenceRequired();
        mob.setAttached(SAVED, new Saved(Bond.NONE, SilkSpool.MAX));
        return level.addFreshEntity(mob);
    }

    private static void tick(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (HornetBrain brain : BRAINS.values()) {
            Mob mob = brain.mob;
            if (mob.isAlive() && ((ServerLevel) mob.level()).isPositionEntityTicking(mob.blockPosition())) brain.tick();
        }
        if (config.naturalSpawns() && server.getTickCount() % 1200 == 0) wander(server.overworld());
    }

    /** Once a minute, maybe lets one wild Hornet appear on the surface near a player. */
    private static void wander(ServerLevel level) {
        if (level.getDifficulty() == Difficulty.PEACEFUL) return;
        if (BRAINS.values().stream().anyMatch(b -> b.mob.level() == level && b.bond().friend().isEmpty())) return;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || level.getRandom().nextDouble() >= config.spawnChancePerMinute()) continue;
            double angle = level.getRandom().nextDouble() * Math.PI * 2;
            BlockPos column = BlockPos.containing(player.getX() + Math.cos(angle) * 24, 0,
                    player.getZ() + Math.sin(angle) * 24);
            if (!level.hasChunkAt(column)) continue;
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (!level.getFluidState(top.below()).isEmpty()) continue;
            if (spawn(level, Vec3.atBottomCenterOf(top), false)) return;
        }
    }

    static Collection<HornetBrain> all() {
        return BRAINS.values();
    }

    public static boolean isHornet(Entity entity) {
        return BRAINS.containsKey(entity.getUUID());
    }

    /** Used by the mixin: a Hornet someone summoned or gave silk to is never removed by the game. */
    public static boolean isKept(Mob mob) {
        return !BRAINS.isEmpty() && mob.isPersistenceRequired() && isHornet(mob);
    }

    /**
     * Used by the mixin for every attempt by a mob to pick a target. Hornet's own targets are chosen by
     * {@link HornetBrain}, never by the skeleton's instincts, and creatures that are not monsters only
     * attack her if she is already fighting them or their owner.
     */
    public static boolean mayTarget(Mob attacker, LivingEntity target) {
        if (BRAINS.isEmpty()) return true;
        if (BRAINS.containsKey(attacker.getUUID())) return false;
        HornetBrain hers = BRAINS.get(target.getUUID());
        return hers == null || attacker instanceof Enemy || hers.isFighting(attacker);
    }
}
