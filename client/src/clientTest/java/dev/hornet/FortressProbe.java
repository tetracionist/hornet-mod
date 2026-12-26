package dev.hornet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The fortress run's knowledge of the world: where a fortress is and how to walk through it. Server thread only. */
public final class FortressProbe {
    /** Cells to stand in, from an outer bridge to the platform of a blaze spawner. */
    public record Route(List<BlockPos> cells, BlockPos spawner) {
    }

    private record Step(BlockPos at, double cost) {
    }

    private static final int REACH = 80;
    private static final Map<String, Integer> KILLS = new java.util.TreeMap<>();

    private FortressProbe() {
    }

    public static ServerLevel nether(MinecraftServer server) {
        return server.getLevel(Level.NETHER);
    }

    /** A blaze spawner that can be walked to from a bridge of its fortress, passing over the first few; or null. */
    public static Route find(MinecraftServer server, int skip) {
        ServerLevel level = nether(server);
        var fortress = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.FORTRESS);
        for (int i = 0; i < 8; i++) {
            var found = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(fortress),
                    new BlockPos(i * 600, 64, 0), 60, false);
            if (found == null) continue;
            var chunk = level.getChunk(found.getFirst());
            var start = level.structureManager().getStartForStructure(SectionPos.bottomOf(chunk), fortress.value(), chunk);
            if (start == null) continue;
            for (StructurePiece piece : start.getPieces()) {
                if (!piece.getClass().getSimpleName().equals("MonsterThrone")) continue;
                Route route = routeTo(level, piece.getBoundingBox(), start.getPieces());
                HornetMod.LOG.info("FORTRESS {} at {}: route of {} cells", i, found.getFirst(),
                        route == null ? 0 : route.cells.size());
                if (route != null && skip-- == 0) return route;
            }
        }
        return null;
    }

    private static Route routeTo(ServerLevel level, BoundingBox throne, List<StructurePiece> pieces) {
        BlockPos middle = throne.getCenter();
        for (int x = middle.getX() - REACH >> 4; x <= middle.getX() + REACH >> 4; x++) {
            for (int z = middle.getZ() - REACH >> 4; z <= middle.getZ() + REACH >> 4; z++) level.getChunk(x, z);
        }
        BlockPos spawner = BlockPos.betweenClosedStream(throne).filter(p -> level.getBlockState(p).is(Blocks.SPAWNER))
                .map(BlockPos::immutable).findFirst().orElse(null);
        if (spawner == null) return null;
        BlockPos goal = BlockPos.betweenClosedStream(new net.minecraft.world.phys.AABB(spawner).inflate(3, 1, 3))
                .map(BlockPos::immutable).filter(p -> p.distSqr(spawner) >= 4 && standable(level, p))
                .min(java.util.Comparator.comparingDouble(p -> p.distSqr(spawner))).orElse(null);
        if (goal == null) return null;

        Map<BlockPos, BlockPos> towards = flood(level, goal, null);
        List<BlockPos> best = null;
        for (StructurePiece piece : pieces) {
            if (!piece.getClass().getSimpleName().startsWith("Bridge")) continue;
            BlockPos c = piece.getBoundingBox().getCenter();
            for (int y = piece.getBoundingBox().minY(); y <= piece.getBoundingBox().maxY(); y++) {
                BlockPos from = new BlockPos(c.getX(), y, c.getZ());
                if (!towards.containsKey(from) || !level.getBlockState(from.below()).is(Blocks.NETHER_BRICKS)) continue;
                List<BlockPos> cells = follow(towards, from);
                if (cells.size() >= 45 && cells.size() <= 130 && (best == null || cells.size() > best.size())) best = cells;
            }
        }
        return best == null ? null : new Route(best, spawner);
    }

    /** A fresh way to a cell from wherever the player has ended up, or null if there is none. */
    public static List<BlockPos> route(MinecraftServer server, BlockPos goal) {
        ServerLevel level = nether(server);
        BlockPos at = player(server).blockPosition();
        Map<BlockPos, BlockPos> towards = flood(level, goal, at);
        for (BlockPos p : BlockPos.withinManhattan(at, 2, 2, 2)) {
            if (towards.containsKey(p)) return follow(towards, p.immutable());
        }
        return null;
    }

    /** Whether the next cells can still be stood in: lava flows once the player's presence wakes the place up. */
    public static boolean clear(MinecraftServer server, List<BlockPos> cells) {
        return cells.stream().allMatch(p -> standable(nether(server), p));
    }

    private static List<BlockPos> follow(Map<BlockPos, BlockPos> towards, BlockPos from) {
        List<BlockPos> cells = new ArrayList<>();
        for (BlockPos p = from; ; p = towards.get(p)) {
            cells.add(p);
            if (towards.get(p).equals(p)) return Collections.unmodifiableList(cells);
        }
    }

    /** Dijkstra outwards from the goal; every cell reached is mapped to the next one on the way to the goal. */
    private static Map<BlockPos, BlockPos> flood(ServerLevel level, BlockPos goal, BlockPos until) {
        Map<BlockPos, BlockPos> towards = new HashMap<>();
        Map<BlockPos, Double> costs = new HashMap<>();
        PriorityQueue<Step> open = new PriorityQueue<>(java.util.Comparator.comparingDouble(Step::cost));
        towards.put(goal, goal);
        costs.put(goal, 0.0);
        open.add(new Step(goal, 0));
        for (Step step; (step = open.poll()) != null; ) {
            if (step.cost > costs.get(step.at)) continue;
            if (until != null && step.at.distManhattan(until) <= 1) break;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos next = step.at.relative(side).above(dy);
                    if (next.distManhattan(goal) > REACH * 2 || Math.abs(next.getX() - goal.getX()) > REACH
                            || Math.abs(next.getZ() - goal.getZ()) > REACH || !standable(level, next)) continue;
                    // Whoever climbs needs room for their head above the lower cell.
                    if (dy != 0 && !empty(level, (dy > 0 ? step.at : next).above(2))) continue;
                    double cost = step.cost + 1 + edges(level, next) * 0.7;
                    if (cost < costs.getOrDefault(next, Double.MAX_VALUE)) {
                        costs.put(next, cost);
                        towards.put(next, step.at);
                        open.add(new Step(next, cost));
                    }
                }
            }
        }
        return towards;
    }

    /** How many of the cells around this one are walls or drops: the route keeps to the middle. */
    private static int edges(ServerLevel level, BlockPos p) {
        int n = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos q = p.offset(dx, 0, dz);
                if (!standable(level, q) && !standable(level, q.above()) && !standable(level, q.below())) n++;
            }
        }
        return n;
    }

    private static boolean standable(ServerLevel level, BlockPos p) {
        if (!empty(level, p) || !empty(level, p.above())) return false;
        BlockState floor = level.getBlockState(p.below());
        VoxelShape shape = floor.getCollisionShape(level, p.below());
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) <= 1 && !floor.is(Blocks.MAGMA_BLOCK)
                && !floor.is(Blocks.SPAWNER);
    }

    private static boolean empty(ServerLevel level, BlockPos p) {
        BlockState state = level.getBlockState(p);
        return state.getFluidState().isEmpty() && !state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE)
                && state.getCollisionShape(level, p).isEmpty();
    }

    public static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().get(0);
    }

    public static boolean summon(MinecraftServer server, BlockPos at) {
        return HornetMod.spawn(nether(server), Vec3.atBottomCenterOf(at), true);
    }

    public static boolean isFriend(MinecraftServer server) {
        return HornetMod.all().stream().anyMatch(b -> b.bond().isFriend(player(server).getUUID()));
    }

    /** Counts what dies from here on, by who struck the last blow. */
    public static void countKills() {
        ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> {
            if (source.getEntity() == null) return;
            String by = HornetMod.isHornet(source.getEntity()) ? "Hornet"
                    : source.getEntity() instanceof ServerPlayer ? "player" : null;
            if (by == null) return;
            String what = by + " " + BuiltInRegistries.ENTITY_TYPE.getKey(victim.getType()).getPath();
            KILLS.merge(what, 1, Integer::sum);
        });
    }

    public static String kills() {
        return KILLS.toString();
    }

    public static int blazesKilled() {
        return KILLS.entrySet().stream().filter(e -> e.getKey().endsWith(" blaze")).mapToInt(Map.Entry::getValue).sum();
    }

    /** What surrounds the player and last hurt them, for the log. */
    public static String surroundings(MinecraftServer server) {
        ServerPlayer p = player(server);
        var hurt = p.getLastDamageSource();
        return "in " + p.level().getBlockState(p.blockPosition()).getBlock().getDescriptionId() + " on "
                + p.level().getBlockState(p.getOnPos()).getBlock().getDescriptionId() + " hurt by "
                + (hurt == null ? "nothing" : hurt.getMsgId() + " " + hurt.getEntity()) + " fire "
                + p.getRemainingFireTicks() + " using " + p.getUseItem() + " effects " + p.getActiveEffects();
    }

    public static String hornet() {
        return HornetMod.all().stream().map(b -> b.mob.blockPosition().toShortString() + " health " + b.mob.getHealth()
                + " silk " + b.silk() + " " + b.casting()).findFirst().orElse("gone");
    }
}
