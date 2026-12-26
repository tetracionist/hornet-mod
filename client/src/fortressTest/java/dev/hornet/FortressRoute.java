package dev.hornet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A walk through the nearest Nether fortress: from somewhere in it to its blaze spawner. For the server thread. */
final class FortressRoute {
    private final ServerLevel nether;
    private final StructureStart fortress;
    final BlockPos start;
    final BlockPos spawner;
    final int length;

    private FortressRoute(ServerLevel nether, StructureStart fortress, BlockPos start, BlockPos spawner, int length) {
        this.nether = nether;
        this.fortress = fortress;
        this.start = start;
        this.spawner = spawner;
        this.length = length;
    }

    /** Finds the fortress nearest to the origin and a route of about this many blocks, or null if there is none. */
    static FortressRoute find(ServerLevel nether, int wanted) {
        Holder<Structure> kind = nether.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.FORTRESS);
        BlockPos near = nether.findNearestMapStructure(HolderSet.direct(kind), BlockPos.ZERO, 40, false);
        if (near == null) return null;
        StructureStart fortress = nether.getChunk(near.getX() >> 4, near.getZ() >> 4).getStartForStructure(kind.value());
        if (fortress == null) return null;
        BoundingBox box = fortress.getBoundingBox();
        for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++) {
            for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++) nether.getChunk(x, z);
        }
        FortressRoute map = new FortressRoute(nether, fortress, null, null, 0);

        // The spawner's platform from which most of the fortress can be reached on foot.
        Map<BlockPos, BlockPos> reachable = Map.of();
        BlockPos spawner = null;
        for (StructurePiece piece : fortress.getPieces()) {
            if (!piece.getClass().getSimpleName().contains("Throne")) continue;
            BoundingBox b = piece.getBoundingBox();
            Map<BlockPos, BlockPos> seen = Map.of();
            for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) {
                if (!map.standable(p) || seen.containsKey(p)) continue;
                Map<BlockPos, BlockPos> flood = map.flood(p.immutable());
                if (flood.size() > seen.size()) seen = flood;
                if (flood.size() > reachable.size()) {
                    reachable = flood;
                    spawner = p.immutable();
                }
            }
        }
        if (spawner == null) return null;

        // The start is the place inside the fortress whose walk is closest to the wanted length.
        Map<BlockPos, Integer> steps = new HashMap<>();
        BlockPos start = null;
        int off = Integer.MAX_VALUE;
        for (Map.Entry<BlockPos, BlockPos> cell : reachable.entrySet()) { // a cell always comes after the one it was reached from
            int walk = cell.getValue() == null ? 0 : steps.get(cell.getValue()) + 1;
            steps.put(cell.getKey(), walk);
            if (Math.abs(walk - wanted) < off && nether.structureManager().structureHasPieceAt(cell.getKey(), fortress)
                    && nether.getBlockState(cell.getKey().below()).is(Blocks.NETHER_BRICKS)) {
                off = Math.abs(walk - wanted);
                start = cell.getKey();
            }
        }
        if (start == null || steps.get(start) < wanted / 2) return null;
        return new FortressRoute(nether, fortress, start, spawner, steps.get(start));
    }

    /** The way between two places, both ends included; empty if there is none. */
    List<BlockPos> path(BlockPos from, BlockPos to) {
        BlockPos begin = standable(from) ? from : nearestStandable(from);
        if (begin == null) return List.of();
        record Node(BlockPos pos, int estimate) {
        }
        Map<BlockPos, BlockPos> back = new HashMap<>();
        Map<BlockPos, Integer> cost = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingInt(Node::estimate));
        cost.put(begin, 0);
        open.add(new Node(begin, 0));
        while (!open.isEmpty() && cost.size() < 30000) {
            BlockPos p = open.poll().pos;
            if (p.equals(to)) {
                LinkedList<BlockPos> way = new LinkedList<>();
                for (BlockPos c = p; c != null; c = back.get(c)) way.addFirst(c);
                return way;
            }
            for (BlockPos n : neighbours(p)) {
                int edges = 0; // keep away from ledges and walls where there is room
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    if (!standable(n.relative(d)) && !standable(n.relative(d).above())) edges++;
                }
                int c = cost.get(p) + 2 + edges * 2;
                if (c < cost.getOrDefault(n, Integer.MAX_VALUE)) {
                    cost.put(n, c);
                    back.put(n, p);
                    open.add(new Node(n, c + 2 * n.distManhattan(to)));
                }
            }
        }
        return List.of();
    }

    /** Where Hornet can be put down beside the start. */
    BlockPos besideStart() {
        return neighbours(start).get(0);
    }

    private BlockPos nearestStandable(BlockPos p) {
        BlockPos best = null;
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
            if (standable(q) && (best == null || q.distSqr(p) < best.distSqr(p))) best = q.immutable();
        }
        return best;
    }

    /** Everything that can be reached on foot, each cell with the one it was reached from. */
    private Map<BlockPos, BlockPos> flood(BlockPos from) {
        BoundingBox around = fortress.getBoundingBox().inflatedBy(4);
        Map<BlockPos, BlockPos> seen = new LinkedHashMap<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        seen.put(from, null);
        open.add(from);
        while (!open.isEmpty() && seen.size() < 40000) {
            BlockPos p = open.poll();
            for (BlockPos n : neighbours(p)) {
                if (seen.containsKey(n) || !around.isInside(n)) continue;
                seen.put(n, p);
                open.add(n);
            }
        }
        return seen;
    }

    private List<BlockPos> neighbours(BlockPos p) {
        List<BlockPos> next = new ArrayList<>(4);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            if (standable(q)) next.add(q);
            else if (standable(q.above()) && open(p.above(2))) next.add(q.above());
            else if (open(q) && open(q.above()) && standable(q.below())) next.add(q.below());
        }
        return next;
    }

    private boolean standable(BlockPos p) {
        if (!open(p) || !open(p.above())) return false;
        BlockState floor = nether.getBlockState(p.below());
        VoxelShape shape = floor.getCollisionShape(nether, p.below());
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) <= 1.0 && !floor.is(Blocks.MAGMA_BLOCK);
    }

    private boolean open(BlockPos p) {
        BlockState state = nether.getBlockState(p);
        return state.getFluidState().isEmpty() && state.getCollisionShape(nether, p).isEmpty() && !state.is(BlockTags.FIRE);
    }
}
