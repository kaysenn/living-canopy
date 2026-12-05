package com.livingcanopy.tree;

import com.livingcanopy.config.LCConfig;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.List;

/**
 * World-gen / chunk-load hook. Chunks are queued by the CHUNK_LOAD event and scanned later, one per tick,
 * so we never do world reads inside the load event itself. Each chunk is scanned exactly once (persisted).
 *
 * Detection: a log sitting on #minecraft:dirt, whose connected log cluster has >= 3 NON-persistent leaves
 * touching it. That rejects player log cabins (player-placed leaves are persistent) and giant structures.
 */
public final class TreeScanner {
    private TreeScanner() {}

    public static boolean scanChunk(ServerWorld w, TreeState st, long key) {
        int cx = ChunkPos.getPackedX(key), cz = ChunkPos.getPackedZ(key);
        WorldChunk chunk = w.getChunkManager().getWorldChunk(cx, cz);
        if (chunk == null) return false;                                   // unloaded again: will be re-queued on next load

        LongOpenHashSet claimed = new LongOpenHashSet();
        ChunkSection[] sections = chunk.getSectionArray();
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection sec = sections[i];
            if (sec.isEmpty() || !sec.hasAny(s -> s.isIn(BlockTags.LOGS))) continue;   // skips ~90% of sections instantly
            int y0 = chunk.getBottomY() + i * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (!Species.isTreeLog(sec.getBlockState(x, y, z))) continue;
                m.set((cx << 4) + x, y0 + y, (cz << 4) + z);
                if (claimed.contains(m.asLong())) continue;
                if (!w.getBlockState(m.down()).isIn(BlockTags.DIRT)) continue;
                BlockPos start = m.toImmutable();
                List<BlockPos> logs = TreeBuilder.floodLogs(w, start, TreeBuilder.sameLog(w, start), 400);
                if (logs == null) { claimed.add(start.asLong()); continue; }
                for (BlockPos p : logs) claimed.add(p.asLong());
                registerCluster(w, st, start, true);
            }
        }
        st.scanned.add(key);
        st.markDirty();
        return true;
    }

    /**
     * Registers (or promotes) the tree that contains the log at {@code start}.
     * @param randomAge true for pre-existing/world-gen trees (random life-stage), false for freshly grown ones.
     */
    public static TreeData registerCluster(ServerWorld w, TreeState st, BlockPos start, boolean randomAge) {
        BlockState ss = w.getBlockState(start);
        if (!Species.isTreeLog(ss)) return null;
        Block logBlock = ss.getBlock();
        List<BlockPos> logs = TreeBuilder.floodLogs(w, start, TreeBuilder.sameLog(w, start), 400);
        if (logs == null || logs.isEmpty()) return null;

        BlockPos anchor = null;
        int maxY = start.getY();
        for (BlockPos p : logs) {
            maxY = Math.max(maxY, p.getY());
            if (!w.getBlockState(p.down()).isIn(BlockTags.DIRT)) continue;
            if (anchor == null || cmp(p, anchor) < 0) anchor = p;          // deterministic -> same anchor from every scan
        }
        if (anchor == null) return null;

        TreeData ex = st.get(anchor);
        if (ex != null) {                                                   // sapling/young tree just grew up
            if (ex.stage.ordinal() < TreeStage.MATURE.ordinal()) promote(w, ex, maxY);
            return ex;
        }
        int natural = 0;
        outer:
        for (BlockPos p : logs) for (Direction d : Direction.values()) {
            BlockState s = w.getBlockState(p.offset(d));
            if (s.isIn(BlockTags.LEAVES) && s.contains(LeavesBlock.PERSISTENT) && !s.get(LeavesBlock.PERSISTENT) && ++natural >= 3) break outer;
        }
        if (natural < 3) return null;

        Random r = w.getRandom();
        TreeData t = new TreeData(anchor);
        Block sap = Species.saplingForLog(logBlock);
        t.species = sap == null ? null : Registries.BLOCK.getId(sap);
        t.stage = TreeStage.MATURE;                                         // vanilla trees are built as "mature"
        t.lifeFactor = 0.75f + r.nextFloat() * 0.5f;
        t.vigor = r.nextFloat();
        t.height = maxY - anchor.getY() + 1;
        t.lastUpdate = w.getTimeOfDay();
        double f = randomAge ? randomInitialFraction(r) : TreeStage.MATURE.start + 0.001;
        t.age = (long) (f * t.lifespan());
        st.add(t);
        TreeLifecycleManager.activate(st, t);
        return t;
    }

    /**
     * The "don't let the whole forest die on the same day" rule. Ages are spread across the lifespan with
     * most trees mature/ancient, and a few already dying or dead so a fresh world already looks lived-in.
     * Combined with per-tree lifeFactor (+/-25%) the die-off is smeared over many in-game days.
     */
    static double randomInitialFraction(Random r) {
        double u = r.nextDouble();
        if (u < 0.55) return lerp(r, TreeStage.MATURE.start, TreeStage.ANCIENT.start);
        if (u < 0.88) return lerp(r, TreeStage.ANCIENT.start, TreeStage.DYING.start);
        if (u < 0.96) return lerp(r, TreeStage.DYING.start, TreeStage.SNAG.start);
        return lerp(r, TreeStage.SNAG.start, TreeStage.FALLEN.start);
    }
    private static double lerp(Random r, double a, double b) { return a + r.nextDouble() * (b - a); }

    static void promote(ServerWorld w, TreeData t, int maxY) {
        t.stage = TreeStage.MATURE;
        t.age = Math.max(t.age, (long) (TreeStage.MATURE.start * t.lifespan()) + 1);
        t.lastUpdate = w.getTimeOfDay();
        t.nextProcess = 0;
        t.failedGrowth = 0;
        t.height = Math.max(1, maxY - t.anchor.getY() + 1);
    }

    private static int cmp(BlockPos a, BlockPos b) {
        int c = Integer.compare(a.getY(), b.getY());
        if (c != 0) return c;
        c = Integer.compare(a.getX(), b.getX());
        return c != 0 ? c : Integer.compare(a.getZ(), b.getZ());
    }
}
