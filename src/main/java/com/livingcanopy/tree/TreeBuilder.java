package com.livingcanopy.tree;

import com.livingcanopy.block.RottingLogBlock;
import com.livingcanopy.block.SenescentLeavesBlock;
import com.livingcanopy.registry.ModBlocks;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.*;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;

import java.util.*;
import java.util.function.Predicate;

/**
 * All world edits for stage transitions. Every method here runs ONLY on a transition or an
 * occasional upkeep pass (>= 1 min apart per tree), never per tick.
 */
public final class TreeBuilder {
    private TreeBuilder() {}
    private static final int SET = Block.NOTIFY_LISTENERS;               // quiet edit (no neighbour updates)
    private static final BlockState AIR = Blocks.AIR.getDefaultState();

    // ------------------------------------------------------------------ helpers
    static BlockState at(ServerWorld w, BlockPos p) {
        return w.isChunkLoaded(p) ? w.getBlockState(p) : AIR;
    }
    static boolean fillable(BlockState s) {
        return (s.isAir() || s.isReplaceable() || s.isIn(BlockTags.LEAVES)) && s.getFluidState().isEmpty();
    }
    static boolean solidBelow(ServerWorld w, BlockPos p) {
        return at(w, p.down()).isSideSolidFullSquare(w, p.down(), Direction.UP);
    }
    static Predicate<BlockState> sameLog(ServerWorld w, BlockPos anchor) {
        Block b = at(w, anchor).getBlock();
        return s -> s.isOf(b);
    }

    /** 26-neighbour flood fill (branches go diagonal). Returns null if the cluster exceeds cap. */
    public static List<BlockPos> floodLogs(ServerWorld w, BlockPos start, Predicate<BlockState> test, int cap) {
        List<BlockPos> out = new ArrayList<>();
        if (!test.test(at(w, start))) return out;
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        seen.add(start.asLong());
        q.add(start);
        while (!q.isEmpty()) {
            BlockPos p = q.poll();
            out.add(p);
            if (out.size() > cap) return null;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                if ((dx | dy | dz) == 0) continue;
                BlockPos n = p.add(dx, dy, dz);
                if (seen.add(n.asLong()) && test.test(at(w, n))) q.add(n);
            }
        }
        return out;
    }

    /**
     * Leaves "owned" by this tree: BFS outward from its logs, accepting a leaf only when its vanilla
     * DISTANCE equals our BFS depth, so we never strip leaves that belong to a closer neighbouring tree.
     */
    public static List<BlockPos> collectLeaves(ServerWorld w, List<BlockPos> logs, int cap) {
        List<BlockPos> out = new ArrayList<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        List<BlockPos> frontier = logs;
        for (int d = 1; d <= 6 && !frontier.isEmpty(); d++) {
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos p : frontier) for (Direction dir : Direction.values()) {
                BlockPos n = p.offset(dir);
                if (!seen.add(n.asLong())) continue;
                BlockState s = at(w, n);
                if (s.isIn(BlockTags.LEAVES) && s.contains(LeavesBlock.DISTANCE)
                        && !(s.contains(LeavesBlock.PERSISTENT) && s.get(LeavesBlock.PERSISTENT))
                        && s.get(LeavesBlock.DISTANCE) == d) {
                    next.add(n); out.add(n);
                    if (out.size() >= cap) return out;
                }
            }
            frontier = next;
        }
        return out;
    }

    public static boolean anchorValid(ServerWorld w, TreeData t) {
        BlockState s = at(w, t.anchor);
        return switch (t.stage) {
            case SAPLING -> s.getBlock() instanceof SaplingBlock;
            case YOUNG, MATURE, ANCIENT, DYING -> Species.isTreeLog(s);
            case SNAG -> s.isOf(ModBlocks.SNAG_LOG);
            case FALLEN -> true;
        };
    }

    // ------------------------------------------------------------------ SAPLING -> YOUNG
    /** Thin 3-4 block trunk with a tiny plus-shaped canopy, built from the species' own log/leaf blocks. */
    public static boolean buildYoung(ServerWorld w, TreeData t, Random r) {
        if (t.species == null || Species.needsGroup(t.species)) return true;   // keep the sapling as-is
        if (!(at(w, t.anchor).getBlock() instanceof SaplingBlock sap)) return false;
        Block log = Species.logForSapling(sap);
        Block leaves = log == null ? null : Species.leavesFor(log);
        if (log == null || leaves == null) return true;                         // unknown modded species: skip visual stage

        int want = 3 + r.nextInt(2), h = 1;
        while (h < want && fillable(at(w, t.anchor.up(h)))) h++;
        if (h < 2) return false;                                                // no headroom

        BlockState logState = log.getDefaultState();
        BlockState leafState = leaves.getDefaultState();
        if (leafState.contains(LeavesBlock.PERSISTENT)) leafState = leafState.with(LeavesBlock.PERSISTENT, false);
        for (int i = 0; i < h; i++) w.setBlockState(t.anchor.up(i), logState, Block.NOTIFY_ALL);
        BlockPos top = t.anchor.up(h - 1);
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            boolean ring = dy == 0;
            if (!ring && Math.abs(dx) + Math.abs(dz) > 1) continue;            // plus shape above/below the middle ring
            if (dx == 0 && dz == 0 && dy <= 0) continue;                        // trunk
            BlockPos p = top.add(dx, dy, dz);
            BlockState cur = at(w, p);
            if (cur.isAir() || cur.isReplaceable()) w.setBlockState(p, leafState, Block.NOTIFY_ALL);
        }
        t.height = h;
        return true;
    }

    // ------------------------------------------------------------------ YOUNG -> MATURE (vanilla/modded generator)
    /**
     * Removes the young tree, puts the sapling back with STAGE=1 and calls SaplingBlock.generate, which
     * runs that species' own configured feature (vanilla OR modded). If the generator can't fit a tree,
     * the young tree is restored from a snapshot, so the player never sees a flicker or a lost tree.
     */
    public static boolean growMature(ServerWorld w, TreeData t, Random r) {
        if (t.species == null) return false;
        if (!(Registries.BLOCK.get(t.species) instanceof SaplingBlock sap)) return false;
        BlockPos a = t.anchor;
        BlockState cur = at(w, a);
        Map<BlockPos, BlockState> snap = new LinkedHashMap<>();
        if (!(cur.getBlock() instanceof SaplingBlock)) {
            List<BlockPos> logs = floodLogs(w, a, sameLog(w, a), 100);
            if (logs == null) return false;
            for (BlockPos p : logs) snap.put(p, at(w, p));
            for (BlockPos p : collectLeaves(w, logs, 200)) snap.put(p, at(w, p));
            for (BlockPos p : snap.keySet()) w.setBlockState(p, AIR, SET);
        }
        BlockState s = sap.getDefaultState().with(SaplingBlock.STAGE, 1);
        w.setBlockState(a, s, SET);
        sap.generate(w, a, s, w.getRandom());         // SaplingBlockMixin#onGenerated promotes TreeData to MATURE
        if (at(w, a).getBlock() instanceof SaplingBlock) {   // failed: no room
            for (Map.Entry<BlockPos, BlockState> e : snap.entrySet()) w.setBlockState(e.getKey(), e.getValue(), SET);
            if (snap.isEmpty()) w.setBlockState(a, cur, SET);
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ MATURE -> ANCIENT
    /** Thicker trunk, root flares, a hollow entrance, hanging vines, moss/podzol around the base. */
    public static void makeAncient(ServerWorld w, TreeData t, Random r) {
        BlockPos a = t.anchor;
        BlockState trunk0 = at(w, a);
        if (!trunk0.contains(PillarBlock.AXIS)) return;
        List<BlockPos> logs = floodLogs(w, a, sameLog(w, a), 500);
        if (logs == null || logs.isEmpty()) return;
        BlockState trunk = trunk0.with(PillarBlock.AXIS, Direction.Axis.Y);
        int by = a.getY();

        // 1) widen the trunk: probability falls off with height so it looks like a flared base
        List<BlockPos> added = new ArrayList<>();
        Set<BlockPos> baseLevel = new HashSet<>();
        for (BlockPos p : new ArrayList<>(logs)) {
            if (p.getY() > by + 2 || at(w, p).get(PillarBlock.AXIS) != Direction.Axis.Y) continue;
            if (p.getY() == by) baseLevel.add(p);
            double chance = p.getY() == by ? 0.55 : p.getY() == by + 1 ? 0.35 : 0.15;
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos n = p.offset(d);
                if (r.nextDouble() < chance && fillable(at(w, n)) && (p.getY() > by || solidBelow(w, n))) {
                    w.setBlockState(n, trunk, Block.NOTIFY_ALL);
                    added.add(n);
                    if (n.getY() == by) baseLevel.add(n);
                }
            }
        }
        // 2) root flares: horizontal logs pointing away from the trunk at ground level
        for (BlockPos q : new ArrayList<>(baseLevel)) for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = q.offset(d);
            if (!baseLevel.contains(n) && r.nextFloat() < 0.22f && fillable(at(w, n)) && solidBelow(w, n))
                w.setBlockState(n, trunk.with(PillarBlock.AXIS, d.getAxis()), Block.NOTIFY_ALL);
        }
        // 3) hollow: carve one added base block whose upper neighbour is still log (a "doorway" under an arch)
        for (BlockPos n : added) if (n.getY() == by && Species.isTreeLog(at(w, n.up()))) {
            w.setBlockState(n, Blocks.MOSS_CARPET.getDefaultState(), Block.NOTIFY_ALL);
            break;
        }
        // 4) hanging vines on the trunk
        for (int i = 0; i < 8; i++) {
            BlockPos lp = logs.get(r.nextInt(logs.size()));
            Direction d = Direction.Type.HORIZONTAL.random(r);
            BlockPos vp = lp.offset(d);
            if (!at(w, vp).isAir()) continue;
            BlockState vine = Blocks.VINE.getDefaultState().with(VineBlock.getFacingProperty(d.getOpposite()), true);
            int len = 1 + r.nextInt(3);
            for (int k = 0; k < len && at(w, vp.down(k)).isAir(); k++) w.setBlockState(vp.down(k), vine, SET);
        }
        scatterGroundCover(w, a, 10, r);
    }

    /** Moss carpet / moss block / podzol patches on dirt near the base ("leaf litter" substitute in 1.21.1). */
    static void scatterGroundCover(ServerWorld w, BlockPos centre, int attempts, Random r) {
        for (int i = 0; i < attempts; i++) {
            int x = centre.getX() + r.nextInt(7) - 3, z = centre.getZ() + r.nextInt(7) - 3;
            BlockPos g = new BlockPos(x, w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            if (!w.isChunkLoaded(g) || !at(w, g).isAir()) continue;
            BlockState below = at(w, g.down());
            if (!below.isIn(BlockTags.DIRT)) continue;
            float f = r.nextFloat();
            if (f < 0.5f) w.setBlockState(g, Blocks.MOSS_CARPET.getDefaultState(), SET);
            else if (f < 0.7f && (below.isOf(Blocks.GRASS_BLOCK) || below.isOf(Blocks.DIRT)))
                w.setBlockState(g.down(), Blocks.MOSS_BLOCK.getDefaultState(), SET);
            else if (below.isOf(Blocks.GRASS_BLOCK) || below.isOf(Blocks.DIRT))
                w.setBlockState(g.down(), Blocks.PODZOL.getDefaultState(), SET);
        }
    }

    // ------------------------------------------------------------------ DYING
    /** progress 0..1 through the DYING phase: more leaves turn yellow/brown, and some fall off. */
    public static void thinLeaves(ServerWorld w, TreeData t, double progress, Random r) {
        List<BlockPos> logs = floodLogs(w, t.anchor, sameLog(w, t.anchor), 500);
        if (logs == null) return;
        int level = Math.min(3, (int) (progress * 4));
        double drop = 0.03 + 0.07 * progress;
        for (BlockPos p : collectLeaves(w, logs, 700)) {
            BlockState s = at(w, p);
            if (r.nextDouble() < drop) {
                w.setBlockState(p, s.getFluidState().getBlockState(), SET);
            } else if (!s.isOf(ModBlocks.SENESCENT_LEAVES) || s.get(SenescentLeavesBlock.DECAY) < level) {
                BlockState n = ModBlocks.SENESCENT_LEAVES.getDefaultState()
                        .with(SenescentLeavesBlock.DECAY, level)
                        .with(LeavesBlock.DISTANCE, s.get(LeavesBlock.DISTANCE))
                        .with(LeavesBlock.PERSISTENT, s.get(LeavesBlock.PERSISTENT))
                        .with(LeavesBlock.WATERLOGGED, s.get(LeavesBlock.WATERLOGGED));
                w.setBlockState(p, n, SET);
            }
        }
    }

    // ------------------------------------------------------------------ DYING -> SNAG
    public static void makeSnag(ServerWorld w, TreeData t) {
        List<BlockPos> logs = floodLogs(w, t.anchor, sameLog(w, t.anchor), 500);
        if (logs == null) return;
        for (BlockPos p : collectLeaves(w, logs, 800)) w.setBlockState(p, at(w, p).getFluidState().getBlockState(), Block.NOTIFY_ALL);
        for (BlockPos p : logs) {
            BlockState s = at(w, p);
            BlockState snag = ModBlocks.SNAG_LOG.getDefaultState();
            if (s.contains(PillarBlock.AXIS)) snag = snag.with(PillarBlock.AXIS, s.get(PillarBlock.AXIS));
            w.setBlockState(p, snag, Block.NOTIFY_ALL);
        }
    }

    // ------------------------------------------------------------------ SNAG -> FALLEN
    /** Removes the trunk above the stump and lays a horizontal run of RottingLog along the ground. */
    public static boolean topple(ServerWorld w, TreeData t, Random r) {
        List<BlockPos> logs = floodLogs(w, t.anchor, s -> s.isOf(ModBlocks.SNAG_LOG), 500);
        if (logs == null || logs.isEmpty()) return false;
        int maxY = logs.stream().mapToInt(BlockPos::getY).max().orElse(t.anchor.getY());
        int len = MathHelper.clamp(maxY - t.anchor.getY() + 1, 3, 8);
        Direction dir = Direction.Type.HORIZONTAL.random(r);

        for (BlockPos p : logs) if (!p.equals(t.anchor)) w.setBlockState(p, AIR, Block.NOTIFY_ALL);
        w.setBlockState(t.anchor, ModBlocks.ROTTING_LOG.getDefaultState(), Block.NOTIFY_ALL);   // the stump
        LongArrayList placed = new LongArrayList();
        placed.add(t.anchor.asLong());
        BlockPos cur = t.anchor;
        BlockState fallen = ModBlocks.ROTTING_LOG.getDefaultState().with(PillarBlock.AXIS, dir.getAxis());
        for (int i = 0; i < len; i++) {
            BlockPos n = cur.offset(dir), target = null;
            for (int dy : new int[]{0, 1, -1}) {        // follow gentle terrain
                BlockPos c = n.up(dy);
                if (fillable(at(w, c)) && solidBelow(w, c)) { target = c; break; }
            }
            if (target == null) break;
            w.setBlockState(target, fallen, Block.NOTIFY_ALL);
            placed.add(target.asLong());
            cur = target;
        }
        t.fallen = placed.toLongArray();
        return true;
    }

    // ------------------------------------------------------------------ FALLEN: decay + humus
    /** @return true when the log has fully rotted away (caller removes the TreeData). */
    public static boolean decay(ServerWorld w, TreeData t, double progress, Random r) {
        int level = Math.min(3, (int) (progress * 4));
        List<BlockPos> live = new ArrayList<>();
        for (long l : t.fallen) {
            BlockPos p = BlockPos.fromLong(l);
            BlockState s = at(w, p);
            if (!s.isOf(ModBlocks.ROTTING_LOG)) continue;
            live.add(p);
            if (s.get(RottingLogBlock.DECAY) != level) w.setBlockState(p, s.with(RottingLogBlock.DECAY, level), Block.NOTIFY_ALL);
        }
        if (live.isEmpty()) return true;                  // player removed it, or it's gone

        if (progress >= 1.0) {
            for (BlockPos p : live) {
                BlockState below = at(w, p.down());
                if (below.isOf(Blocks.GRASS_BLOCK) || below.isOf(Blocks.DIRT)) w.setBlockState(p.down(), Blocks.PODZOL.getDefaultState(), SET);
                boolean carpet = solidBelow(w, p) && r.nextFloat() < 0.5f;
                w.setBlockState(p, carpet ? Blocks.MOSS_CARPET.getDefaultState() : AIR, Block.NOTIFY_ALL);
            }
            return true;
        }
        // life returns: podzol under the log, mushrooms + moss beside it
        BlockPos p = live.get(r.nextInt(live.size()));
        BlockState below = at(w, p.down());
        if ((below.isOf(Blocks.GRASS_BLOCK) || below.isOf(Blocks.DIRT)) && r.nextFloat() < 0.6f)
            w.setBlockState(p.down(), Blocks.PODZOL.getDefaultState(), SET);
        Direction d = Direction.Type.HORIZONTAL.random(r);
        BlockPos n = p.offset(d);
        if (at(w, n).isAir() && at(w, n.down()).isIn(BlockTags.DIRT)) {
            if (at(w, n.down()).isOf(Blocks.GRASS_BLOCK) && r.nextFloat() < 0.4f) w.setBlockState(n.down(), Blocks.PODZOL.getDefaultState(), SET);
            BlockState plant = r.nextFloat() < 0.35f ? Blocks.MOSS_CARPET.getDefaultState()
                    : (r.nextBoolean() ? Blocks.BROWN_MUSHROOM : Blocks.RED_MUSHROOM).getDefaultState();
            if (plant.canPlaceAt(w, n)) w.setBlockState(n, plant, SET);
        }
        return false;
    }

    // ------------------------------------------------------------------ withering
    public static void wither(ServerWorld w, TreeData t) {
        BlockPos a = t.anchor;
        if (t.stage == TreeStage.YOUNG) {
            List<BlockPos> logs = floodLogs(w, a, sameLog(w, a), 100);
            if (logs != null) {
                for (BlockPos p : collectLeaves(w, logs, 200)) w.setBlockState(p, AIR, Block.NOTIFY_ALL);
                for (BlockPos p : logs) w.setBlockState(p, AIR, Block.NOTIFY_ALL);
            }
        }
        BlockState bush = Blocks.DEAD_BUSH.getDefaultState();
        w.setBlockState(a, bush.canPlaceAt(w, a) ? bush : AIR, Block.NOTIFY_ALL);
    }
}
