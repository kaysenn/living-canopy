package com.livingcanopy.tree;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.PersistentState;

import java.util.*;

/** Per-world store: the persisted tree records plus transient indices and work queues. */
public class TreeState extends PersistentState {
    public static final PersistentState.Type<TreeState> TYPE =
            new PersistentState.Type<>(TreeState::new, TreeState::fromNbt, DataFixTypes.LEVEL);

    // persisted
    final Long2ObjectOpenHashMap<TreeData> trees = new Long2ObjectOpenHashMap<>();   // anchor -> data
    final LongOpenHashSet scanned = new LongOpenHashSet();                            // chunks already scanned for vanilla trees
    // transient indices / queues
    final Long2ObjectOpenHashMap<List<TreeData>> byChunk = new Long2ObjectOpenHashMap<>();
    final ArrayDeque<TreeData> queue = new ArrayDeque<>();     // round-robin of ACTIVE (loaded-chunk) trees
    final ArrayDeque<Long> scanQueue = new ArrayDeque<>();
    final LongOpenHashSet pendingScan = new LongOpenHashSet();

    public static TreeState get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, "living_canopy_trees");
    }

    public static long chunkKey(BlockPos p) { return ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4); }

    public TreeData get(BlockPos p) { return trees.get(p.asLong()); }

    public void add(TreeData t) {
        trees.put(t.anchor.asLong(), t);
        byChunk.computeIfAbsent(chunkKey(t.anchor), k -> new ArrayList<>()).add(t);
        markDirty();
    }

    public void remove(TreeData t) {
        trees.remove(t.anchor.asLong());
        List<TreeData> l = byChunk.get(chunkKey(t.anchor));
        if (l != null) l.remove(t);
        t.active = false;
        markDirty();
    }

    public int countLiving(long chunkKey) {
        List<TreeData> l = byChunk.get(chunkKey);
        if (l == null) return 0;
        int n = 0;
        for (TreeData t : l) if (t.stage.living()) n++;
        return n;
    }

    /** Trees whose anchor is within r blocks of p. Uses the chunk index, never a world scan. */
    public List<TreeData> near(BlockPos p, int r) {
        List<TreeData> out = new ArrayList<>();
        for (int cx = (p.getX() - r) >> 4; cx <= (p.getX() + r) >> 4; cx++)
            for (int cz = (p.getZ() - r) >> 4; cz <= (p.getZ() + r) >> 4; cz++) {
                List<TreeData> l = byChunk.get(ChunkPos.toLong(cx, cz));
                if (l == null) continue;
                for (TreeData t : l) if (t.anchor.getSquaredDistance(p) <= (double) r * r) out.add(t);
            }
        return out;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        NbtList list = new NbtList();
        for (TreeData t : trees.values()) list.add(t.toNbt());
        nbt.put("trees", list);
        nbt.putLongArray("scanned", scanned.toLongArray());
        return nbt;
    }

    public static TreeState fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        TreeState s = new TreeState();
        NbtList list = nbt.getList("trees", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) s.add(TreeData.fromNbt(list.getCompound(i)));
        for (long l : nbt.getLongArray("scanned")) s.scanned.add(l);
        return s;
    }
}
