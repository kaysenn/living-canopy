package com.livingcanopy.tree;

import com.livingcanopy.config.LCConfig;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/**
 * One lightweight record per tree. NOT per block: logs/leaves are located by flood-fill from
 * {@link #anchor} only when a stage transition actually happens.
 *
 * Age is "effective ticks": it advances by (elapsed world time x growth rate), so a tree in a
 * chunk that was unloaded simply catches up the next time it is processed.
 */
public final class TreeData {
    public final BlockPos anchor;         // lowest/min-corner base log (or the sapling block itself)
    public Identifier species;            // sapling block id; null if unknown (modded, no mapping)
    public TreeStage stage = TreeStage.SAPLING;   // stage currently BUILT in the world
    public long age;                      // effective ticks
    public long lastUpdate;               // world time of last processing
    public float lifeFactor = 1f;         // 0.75..1.25, so a forest doesn't die in lock-step
    public float vigor = 0.5f;            // tie-breaker for overcrowding
    public int height = 4;
    public int failedGrowth;
    public long[] fallen = new long[0];   // block positions of the fallen log (FALLEN stage)

    // transient scheduler state
    public boolean active, queued;
    public long nextProcess;

    public TreeData(BlockPos anchor) { this.anchor = anchor.toImmutable(); }

    public double lifespan() {
        LCConfig c = LCConfig.get();
        return c.baseLifespanDays * 24000.0 * c.treeLifespanMultiplier * lifeFactor;
    }
    public double fraction() { return age / lifespan(); }

    public NbtCompound toNbt() {
        NbtCompound n = new NbtCompound();
        n.putLong("pos", anchor.asLong());
        if (species != null) n.putString("species", species.toString());
        n.putByte("stage", (byte) stage.ordinal());
        n.putLong("age", age);
        n.putLong("last", lastUpdate);
        n.putFloat("lf", lifeFactor);
        n.putFloat("vigor", vigor);
        n.putInt("h", height);
        n.putInt("fail", failedGrowth);
        if (fallen.length > 0) n.putLongArray("fallen", fallen);
        return n;
    }

    public static TreeData fromNbt(NbtCompound n) {
        TreeData t = new TreeData(BlockPos.fromLong(n.getLong("pos")));
        if (n.contains("species")) t.species = Identifier.tryParse(n.getString("species"));
        t.stage = TreeStage.values()[Math.min(n.getByte("stage"), TreeStage.values().length - 1)];
        t.age = n.getLong("age");
        t.lastUpdate = n.getLong("last");
        t.lifeFactor = n.getFloat("lf");
        t.vigor = n.getFloat("vigor");
        t.height = n.getInt("h");
        t.failedGrowth = n.getInt("fail");
        t.fallen = n.getLongArray("fallen");
        return t;
    }
}
