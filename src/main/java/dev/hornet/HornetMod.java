package dev.hornet;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.hornet.core.Bond;
import dev.hornet.core.Skill;
import dev.hornet.core.SilkSpool;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hornet is a vanilla wither skeleton carrying a saved {@link Saved} attachment. Nothing is added to the
 * registries, so unmodified clients can join; everything she does is driven here by {@link HornetBrain}.
 */
public final class HornetMod implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("hornet");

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

    public static final AttachmentType<Saved> SAVED = AttachmentRegistry.createPersistent(Compat.id("hornet"), Saved.CODEC);

    static HornetConfig config;
    private static final Map<UUID, HornetBrain> BRAINS = new HashMap<>();

    @Override
    public void onInitialize() {
        config = HornetConfig.load(FabricLoader.getInstance().getConfigDir().resolve("hornet.properties"));

        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mob mob && mob.hasAttached(SAVED)) BRAINS.put(mob.getUUID(), new HornetBrain(mob));
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            HornetBrain brain = BRAINS.get(entity.getUUID());
            if (brain != null && brain.mob == entity) BRAINS.remove(entity.getUUID());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> BRAINS.clear());
        ServerTickEvents.END_SERVER_TICK.register(HornetMod::tick);

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            HornetBrain brain = BRAINS.get(victim.getUUID());
            return brain == null || brain.allowDamage(source);
        });

        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            // The client sends a positioned interaction first and a plain one second; answer only the latter.
            if (hit != null || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer sp)
                    || player.isSpectator()) {
                return InteractionResult.PASS;
            }
            HornetBrain brain = BRAINS.get(entity.getUUID());
            return brain == null ? InteractionResult.PASS : brain.interact(sp);
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
                Commands.literal("hornet").requires(Compat::isOperator)
                        .then(Commands.literal("summon").executes(c -> {
                            CommandSourceStack src = c.getSource();
                            boolean ok = spawn(src.getLevel(), src.getPosition());
                            if (ok) src.sendSuccess(() -> Component.literal("Hornet has arrived."), true);
                            else src.sendFailure(Component.literal("Hornet could not be summoned here."));
                            return ok ? 1 : 0;
                        }))
                        .then(Commands.literal("skill").then(Commands.argument("skill", StringArgumentType.word())
                                .suggests((c, b) -> {
                                    Arrays.stream(Skill.values()).map(Skill::id)
                                            .filter(id -> id.startsWith(b.getRemainingLowerCase())).forEach(b::suggest);
                                    return b.buildFuture();
                                })
                                .executes(c -> castNearest(c.getSource(), StringArgumentType.getString(c, "skill")))))));
    }

    private static int castNearest(CommandSourceStack src, String id) {
        Skill skill = Arrays.stream(Skill.values()).filter(k -> k.id().equals(id)).findFirst().orElse(null);
        if (skill == null) {
            src.sendFailure(Component.literal("Unknown skill: " + id));
            return 0;
        }
        HornetBrain nearest = null;
        for (HornetBrain b : BRAINS.values()) {
            if (b.mob.level() == src.getLevel() && (nearest == null || b.mob.distanceToSqr(src.getPosition())
                    < nearest.mob.distanceToSqr(src.getPosition()))) nearest = b;
        }
        if (nearest == null) {
            src.sendFailure(Component.literal("There is no Hornet loaded in this dimension."));
            return 0;
        }
        nearest.force(skill);
        src.sendSuccess(() -> Component.literal("Hornet uses " + id + "."), false);
        return 1;
    }

    static boolean spawn(ServerLevel level, Vec3 pos) {
        Mob mob = Compat.createHornetBody(level);
        if (mob == null) return false;
        mob.setPos(pos.x, pos.y, pos.z);
        mob.setCustomName(Component.literal("Hornet"));
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        Compat.dress(mob);
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0);
        mob.setHealth(mob.getMaxHealth());
        mob.setAttached(SAVED, new Saved(Bond.NONE, SilkSpool.MAX));
        return level.addFreshEntity(mob);
    }

    private static void tick(MinecraftServer server) {
        for (HornetBrain brain : new ArrayList<>(BRAINS.values())) {
            Entity e = brain.mob;
            if (e.isAlive() && ((ServerLevel) e.level()).isPositionEntityTicking(e.blockPosition())) brain.tick();
        }
        if (config.naturalSpawns() && server.getTickCount() % 1200 == 0) wander(server.overworld());
    }

    /** Occasionally lets one wild Hornet appear on the surface near a player. */
    private static void wander(ServerLevel level) {
        if (level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) return;
        if (BRAINS.values().stream().anyMatch(b -> b.bond().friend().isEmpty())) return;
        List<ServerPlayer> players = level.players();
        for (ServerPlayer player : players) {
            if (player.isSpectator() || level.random.nextDouble() >= config.spawnChancePerMinute()) continue;
            double angle = level.random.nextDouble() * Math.PI * 2;
            BlockPos column = BlockPos.containing(player.getX() + Math.cos(angle) * 24, 0,
                    player.getZ() + Math.sin(angle) * 24);
            if (!level.hasChunkAt(column)) continue;
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (!level.getFluidState(top.below()).isEmpty()) continue;
            if (spawn(level, Vec3.atBottomCenterOf(top))) return;
        }
    }

    static boolean isHornet(Entity e) {
        return BRAINS.containsKey(e.getUUID());
    }

}
