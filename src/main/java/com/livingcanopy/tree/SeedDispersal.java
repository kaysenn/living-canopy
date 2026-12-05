package com.livingcanopy.tree;

import com.livingcanopy.config.LCConfig;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.SaplingBlock;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;

/**
 * Seeds are REAL item entities (so players can collect them, and leaf-decay saplings use the same path),
 * but we pre-validate the landing spot so we never spawn pointless entities, and planting is handled by a
 * 20-tick-gated mixin hook on ItemEntity - no scanning of items.
 */
public final class SeedDispersal {
    private SeedDispersal() {}

    /** Called from the staggered scheduler for MATURE/ANCIENT trees. */
    public static void disperse(ServerWorld w, TreeState st, TreeData t, Random r) {
        LCConfig c = LCConfig.get();
        if (!c.enableSelfPlanting || t.species == null || r.nextDouble() >= c.seedDropChance) return;
        Block sap = Registries.BLOCK.get(t.species);
        if (!(sap instanceof SaplingBlock)) return;

        int R = c.seedDispersalRadius;
        double ang = r.nextDouble() * Math.PI * 2, dist = Math.sqrt(r.nextDouble()) * R;
        double[] wind = wind(w);
        double drift = c.windInfluence * R * r.nextDouble() * (w.isRaining() ? 1.5 : 1.0);
        int x = t.anchor.getX() + (int) Math.round(Math.cos(ang) * dist + wind[0] * drift);
        int z = t.anchor.getZ() + (int) Math.round(Math.sin(ang) * dist + wind[1] * drift);
        if (!w.isChunkLoaded(new BlockPos(x, t.anchor.getY(), z))) return;

        BlockPos g = ground(w, x, z);
        for (int i = 0; i < c.slopeSteps; i++) g = downhill(w, g);          // seeds roll downslope
        if (!canGerminate(w, st, g, (SaplingBlock) sap)) return;

        ItemEntity e = new ItemEntity(w, g.getX() + 0.5, g.getY() + 0.2, g.getZ() + 0.5, new ItemStack(sap),
                (r.nextDouble() - 0.5) * 0.04, 0.1, (r.nextDouble() - 0.5) * 0.04);
        e.setToDefaultPickupDelay();
        w.spawnEntity(e);
    }

    /** Deterministic daily wind direction (unit vector); one hash per day, no state. */
    public static double[] wind(ServerWorld w) {
        long h = (w.getTimeOfDay() / 24000L + 1) * 0x9E3779B97F4A7C15L;
        h ^= (h >>> 32);
        double a = (h & 0xFFFFL) / 65535.0 * Math.PI * 2;
        return new double[]{Math.cos(a), Math.sin(a)};
    }

    static BlockPos ground(ServerWorld w, int x, int z) {
        return new BlockPos(x, w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    static BlockPos downhill(ServerWorld w, BlockPos g) {
        BlockPos best = g;
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos probe = g.offset(d);
            if (!w.isChunkLoaded(probe)) continue;
            BlockPos n = ground(w, probe.getX(), probe.getZ());
            if (n.getY() < best.getY()) best = n;
        }
        return best;
    }

    /** Shared by dispersal and the ItemEntity mixin: soil, light, headroom, space, climate, density. */
    public static boolean canGerminate(ServerWorld w, TreeState st, BlockPos pos, SaplingBlock sap) {
        if (!w.isChunkLoaded(pos)) return false;
        if (!w.getBlockState(pos.down()).isIn(BlockTags.DIRT)) return false;          // dirt, grass, podzol, moss, mud...
        BlockState here = w.getBlockState(pos);
        if (!(here.isAir() || here.isReplaceable()) || !here.getFluidState().isEmpty()) return false;
        if (!sap.getDefaultState().canPlaceAt(w, pos)) return false;
        if (Math.max(w.getLightLevel(LightType.SKY, pos), w.getLightLevel(LightType.BLOCK, pos)) < 9) return false;
        for (int i = 1; i <= 4; i++) if (w.getBlockState(pos.up(i)).isSolidBlock(w, pos.up(i))) return false;
        for (TreeData n : st.near(pos, 1)) if (n.stage.living()) return false;      // already occupied
        if (st.countLiving(TreeState.chunkKey(pos)) >= LCConfig.get().maxForestDensity) return false;
        return Species.biomeFit(w, pos, Registries.BLOCK.getId(sap)) >= 0.35;
    }

    /** Called by ItemEntityMixin (server side, itemAge >= 100, every 20 ticks). */
    public static void tryGerminate(ServerWorld w, ItemEntity item) {
        LCConfig c = LCConfig.get();
        if (!c.enabled || !c.enableSelfPlanting || !item.isOnGround()) return;
        if (item.getOwner() != null) return;                                       // player-dropped items are left alone
        ItemStack stack = item.getStack();
        if (!(stack.getItem() instanceof BlockItem bi) || !(bi.getBlock() instanceof SaplingBlock sap)) return;
        BlockPos pos = item.getBlockPos();
        TreeState st = TreeState.get(w);
        if (!canGerminate(w, st, pos, sap)) return;
        BlockState planted = sap.getDefaultState();
        w.setBlockState(pos, planted);
        stack.decrement(1);
        if (stack.isEmpty()) item.discard();
        TreeLifecycleManager.ensureTracked(w, pos, planted);
    }
}
