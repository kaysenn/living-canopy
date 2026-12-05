package com.livingcanopy.tree;

import com.livingcanopy.config.LCConfig;
import com.livingcanopy.registry.ModBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SaplingBlock;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryEntry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;

import java.util.HashMap;
import java.util.Map;

/**
 * Tags tell us "this is a log / leaf / sapling", but not WHICH sapling belongs to a log.
 * We resolve that by naming convention (x_log -> x_sapling | x_propagule) with a config override
 * map, cache the result, and degrade gracefully (no dispersal / no young-stage visuals) when unknown.
 */
public final class Species {
    private Species() {}
    private static final Map<Block, Block> SAPLING = new HashMap<>(), LOG = new HashMap<>(), LEAVES = new HashMap<>();

    public static boolean isTreeLog(BlockState s) {
        return s.isIn(BlockTags.LOGS) && !s.isOf(ModBlocks.SNAG_LOG) && !s.isOf(ModBlocks.ROTTING_LOG);
    }

    private static String base(String path) {
        return path.replace("stripped_", "").replaceAll("_(log|wood|stem|hyphae|sapling|propagule|leaves)$", "");
    }

    private static Block nz(Block b) { return b == Blocks.AIR ? null : b; }

    private static Block find(Identifier ns, String path) {
        Identifier id = Identifier.of(ns.getNamespace(), path);
        return Registries.BLOCK.containsId(id) ? Registries.BLOCK.get(id) : Blocks.AIR;
    }

    public static Block saplingForLog(Block log) {
        return nz(SAPLING.computeIfAbsent(log, l -> {
            Identifier id = Registries.BLOCK.getId(l);
            String ov = LCConfig.get().saplingOverrides.get(id.toString());
            if (ov != null) {
                Identifier o = Identifier.tryParse(ov);
                if (o != null && Registries.BLOCK.containsId(o)) return Registries.BLOCK.get(o);
            }
            String b = base(id.getPath());
            for (String suf : new String[]{"_sapling", "_propagule"}) {
                Block c = find(id, b + suf);
                if (c instanceof SaplingBlock) return c;
            }
            return Blocks.AIR;
        }));
    }

    public static Block logForSapling(Block sapling) {
        return nz(LOG.computeIfAbsent(sapling, s -> {
            Identifier id = Registries.BLOCK.getId(s);
            for (Map.Entry<String, String> e : LCConfig.get().saplingOverrides.entrySet())
                if (e.getValue().equals(id.toString())) {
                    Identifier o = Identifier.tryParse(e.getKey());
                    if (o != null && Registries.BLOCK.containsId(o)) return Registries.BLOCK.get(o);
                }
            String b = base(id.getPath());
            if (b.equals("mangrove")) return find(id, "mangrove_log");
            Block c = find(id, b + "_log");
            return c != Blocks.AIR ? c : find(id, b + "_stem");
        }));
    }

    public static Block leavesFor(Block log) {
        return nz(LEAVES.computeIfAbsent(log, l -> {
            Identifier id = Registries.BLOCK.getId(l);
            return find(id, base(id.getPath()) + "_leaves");
        }));
    }

    public static boolean needsGroup(Identifier species) {
        return species != null && LCConfig.get().groupSaplings.contains(species.toString());
    }

    /** Preferred temperature per species family; unknown species use 0.7 (temperate). */
    public static double idealTemp(String p) {
        if (p.contains("spruce")) return 0.25;
        if (p.contains("birch")) return 0.6;
        if (p.contains("jungle")) return 0.95;
        if (p.contains("acacia")) return 1.1;
        if (p.contains("cherry")) return 0.5;
        if (p.contains("mangrove")) return 0.85;
        return 0.7;
    }

    /** ~0.15 (hostile climate) .. 1.15 (ideal forest biome). */
    public static double biomeFit(ServerWorld w, BlockPos p, Identifier species) {
        RegistryEntry<Biome> b = w.getBiome(p);
        double ideal = species == null ? 0.7 : idealTemp(species.getPath());
        double fit = 1.0 - Math.min(0.85, Math.abs(b.value().getTemperature() - ideal) * 0.9);
        if (b.isIn(BiomeTags.IS_FOREST) || b.isIn(BiomeTags.IS_TAIGA) || b.isIn(BiomeTags.IS_JUNGLE)) fit *= 1.15;
        return fit;
    }
}
