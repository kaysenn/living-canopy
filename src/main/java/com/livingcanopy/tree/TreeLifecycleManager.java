package com.livingcanopy.tree;

import com.livingcanopy.config.LCConfig;
import com.livingcanopy.registry.ModBlocks;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.SaplingBlock;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.WorldChunk;

import java.util.List;

/**
 * The staggered scheduler.
 *
 * Cost model: zero work per block, zero work per tick per tree. Each server tick we
 *   (1) scan at most `scanChunksPerTick` freshly-loaded chunks for vanilla trees, and
 *   (2) process at most `maxTreesPerTick` trees from a round-robin queue holding ONLY trees in loaded chunks.
 * A tree is touched at most once per `processIntervalTicks`. Age is derived from elapsed world time, so
 * skipping/lagging/unloading never loses growth - it is caught up on the next pass.
 */
public final class TreeLifecycleManager {
    private TreeLifecycleManager() {}

    public static void init() {
        ServerChunkEvents.CHUNK_LOAD.register(TreeLifecycleManager::onChunkLoad);
        ServerChunkEvents.CHUNK_UNLOAD.register(TreeLifecycleManager::onChunkUnload);
        ServerTickEvents.END_WORLD_TICK.register(TreeLifecycleManager::tick);
    }

    // ------------------------------------------------------------------ events
    private static void onChunkLoad(ServerWorld w, WorldChunk chunk) {
        LCConfig c = LCConfig.get();
        if (!c.enabled) return;
        TreeState st = TreeState.get(w);
        long key = chunk.getPos().toLong();
        List<TreeData> list = st.byChunk.get(key);
        if (list != null) for (TreeData t : list) activate(st, t);
        if (c.scanExistingTrees && !st.scanned.contains(key) && st.pendingScan.add(key)) st.scanQueue.add(key);
    }

    private static void onChunkUnload(ServerWorld w, WorldChunk chunk) {
        TreeState st = TreeState.get(w);
        List<TreeData> list = st.byChunk.get(chunk.getPos().toLong());
        if (list != null) for (TreeData t : list) t.active = false;      // dropped lazily from the queue
    }

    static void activate(TreeState st, TreeData t) {
        t.active = true;
        if (!t.queued) { t.queued = true; st.queue.add(t); }
    }

    // ------------------------------------------------------------------ tick
    private static void tick(ServerWorld w) {
        LCConfig c = LCConfig.get();
        if (!c.enabled) return;
        TreeState st = TreeState.get(w);

        for (int i = 0; i < c.scanChunksPerTick; i++) {
            Long k = st.scanQueue.poll();
            if (k == null) break;
            st.pendingScan.remove(k.longValue());
            TreeScanner.scanChunk(w, st, k);
        }

        long now = w.getTimeOfDay();
        int work = 0, polls = 0;
        while (work < c.maxTreesPerTick && polls++ < c.maxTreesPerTick * 8 && !st.queue.isEmpty()) {
            TreeData t = st.queue.poll();
            if (!t.active || st.get(t.anchor) != t) { t.queued = false; continue; }   // unloaded or removed
            if (now < t.nextProcess) { st.queue.add(t); continue; }                    // cheap skip
            process(w, st, t, now);
            work++;
            if (t.active && st.get(t.anchor) == t) st.queue.add(t); else t.queued = false;
        }
    }

    // ------------------------------------------------------------------ per-tree update
    private static void process(ServerWorld w, TreeState st, TreeData t, long now) {
        LCConfig c = LCConfig.get();
        if (!w.isChunkLoaded(t.anchor)) return;
        if (!TreeBuilder.anchorValid(w, t)) { st.remove(t); return; }     // felled/burned/replaced by the player or a feature

        Random r = w.getRandom();
        long dt = Math.max(0, now - t.lastUpdate);
        t.lastUpdate = now;
        double rate = t.stage.ordinal() < TreeStage.MATURE.ordinal() ? growthRate(w, t, r) : 1.0;
        t.age += (long) (dt * rate);

        TreeStage target = TreeStage.at(t.fraction());
        boolean advanced = false;
        for (int steps = 0; steps < 2 && t.stage.ordinal() < target.ordinal(); steps++) {
            if (!advance(w, st, t, t.stage.next(), r)) break;
            if (st.get(t.anchor) != t) return;                              // removed during transition
            advanced = true;
        }
        if (!advanced && st.get(t.anchor) == t) periodic(w, st, t, r);

        boolean behind = advanced && t.stage.ordinal() < target.ordinal();
        t.nextProcess = behind ? now : now + c.processIntervalTicks;       // catch up quickly after long unloads
        st.markDirty();
    }

    /** Biome fit x light x water proximity x soil. Only used while the tree is still growing. */
    private static double growthRate(ServerWorld w, TreeData t, Random r) {
        BlockPos p = t.anchor;
        double biome = Species.biomeFit(w, p, t.species);
        int light = Math.max(w.getLightLevel(LightType.SKY, p.up()), w.getLightLevel(LightType.BLOCK, p.up()));
        double lightF = MathHelper.clamp((light - 5) / 10.0, 0.1, 1.0);
        double water = nearWater(w, p, r) ? 1.25 : 1.0;
        BlockState below = w.getBlockState(p.down());
        double soil = (below.isOf(net.minecraft.block.Blocks.PODZOL) || below.isOf(net.minecraft.block.Blocks.MOSS_BLOCK)) ? 1.5 : 1.0;  // humus bonus
        return MathHelper.clamp(biome * lightF * water * soil, 0.05, 3.0);
    }

    /** 12 random probes instead of a 9x9x5 volume scan. */
    private static boolean nearWater(ServerWorld w, BlockPos p, Random r) {
        for (int i = 0; i < 12; i++) {
            BlockPos q = p.add(r.nextInt(9) - 4, r.nextInt(5) - 2, r.nextInt(9) - 4);
            if (w.isChunkLoaded(q) && w.getFluidState(q).isIn(net.minecraft.registry.tag.FluidTags.WATER)) return true;
        }
        return false;
    }

    private static boolean advance(ServerWorld w, TreeState st, TreeData t, TreeStage next, Random r) {
        boolean ok = switch (next) {
            case YOUNG -> TreeBuilder.buildYoung(w, t, r);
            case MATURE -> TreeBuilder.growMature(w, t, r);
            case ANCIENT -> { TreeBuilder.makeAncient(w, t, r); yield true; }
            case DYING -> true;                                             // leaves thin out in periodic()
            case SNAG -> { TreeBuilder.makeSnag(w, t); yield true; }
            case FALLEN -> {
                if (!LCConfig.get().enableFallenLogs) yield false;         // snag stands forever
                if (!TreeBuilder.topple(w, t, r)) { st.remove(t); yield false; }
                yield true;
            }
            default -> false;
        };
        if (!ok) {
            if ((next == TreeStage.YOUNG || next == TreeStage.MATURE) && st.get(t.anchor) == t && ++t.failedGrowth >= 3) {
                TreeBuilder.wither(w, t);                                   // no room / can't grow: weak sapling dies
                st.remove(t);
            }
            return false;
        }
        if (t.stage.ordinal() < next.ordinal()) t.stage = next;             // growMature's hook may already have set MATURE
        t.failedGrowth = 0;
        return true;
    }

    private static void periodic(ServerWorld w, TreeState st, TreeData t, Random r) {
        switch (t.stage) {
            case SAPLING, YOUNG -> { if (isOvercrowded(w, st, t, r)) { TreeBuilder.wither(w, t); st.remove(t); } }
            case MATURE, ANCIENT -> SeedDispersal.disperse(w, st, t, r);   // stops automatically once DYING
            case DYING -> TreeBuilder.thinLeaves(w, t, MathHelper.clamp((t.fraction() - TreeStage.DYING.start) / TreeStage.DYING_SPAN, 0, 1), r);
            case FALLEN -> {
                double progress = MathHelper.clamp((t.fraction() - TreeStage.FALLEN.start) / TreeStage.FALLEN_SPAN, 0, 1.0001);
                if (TreeBuilder.decay(w, t, progress, r)) st.remove(t);
            }
            default -> {}
        }
    }

    /** A sapling/young tree withers if >= crowdThreshold STRONGER living neighbours are within crowdRadius, or it is deeply shaded. */
    private static boolean isOvercrowded(ServerWorld w, TreeState st, TreeData t, Random r) {
        LCConfig c = LCConfig.get();
        int stronger = 0;
        for (TreeData n : st.near(t.anchor, c.crowdRadius)) {
            if (n == t || !n.stage.living()) continue;
            boolean s = n.stage.ordinal() != t.stage.ordinal() ? n.stage.ordinal() > t.stage.ordinal()
                    : (n.vigor != t.vigor ? n.vigor > t.vigor : n.anchor.asLong() > t.anchor.asLong());
            if (s) stronger++;
        }
        if (stronger >= c.crowdThreshold) return true;
        int light = Math.max(w.getLightLevel(LightType.SKY, t.anchor.up()), w.getLightLevel(LightType.BLOCK, t.anchor.up()));
        return t.stage == TreeStage.SAPLING && light < 6 && r.nextFloat() < 0.15f;
    }

    // ------------------------------------------------------------------ called from mixins / seed planting
    /** Registers a sapling block as a tracked tree (idempotent). */
    public static void ensureTracked(ServerWorld w, BlockPos pos, BlockState state) {
        TreeState st = TreeState.get(w);
        if (st.get(pos) != null) return;
        Random r = w.getRandom();
        TreeData t = new TreeData(pos);
        t.species = Registries.BLOCK.getId(state.getBlock());
        t.stage = TreeStage.SAPLING;
        t.lifeFactor = 0.75f + r.nextFloat() * 0.5f;
        t.vigor = r.nextFloat();
        t.lastUpdate = w.getTimeOfDay();
        st.add(t);
        activate(st, t);
    }

    /** Called after SaplingBlock#generate: if a tree actually appeared, (re)register/promote it as MATURE. */
    public static void onSaplingGenerated(ServerWorld w, BlockPos pos) {
        if (!LCConfig.get().enabled) return;
        if (w.getBlockState(pos).getBlock() instanceof SaplingBlock) return;   // stage flip only, or no room
        TreeScanner.registerCluster(w, TreeState.get(w), pos, false);
    }
}
