package com.livingcanopy.registry;

import com.livingcanopy.LivingCanopy;
import com.livingcanopy.block.RottingLogBlock;
import com.livingcanopy.block.SenescentLeavesBlock;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.MapColor;
import net.minecraft.block.PillarBlock;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;

public final class ModBlocks {
    public static final Block SNAG_LOG = register("snag_log",
            new PillarBlock(AbstractBlock.Settings.copy(Blocks.OAK_LOG).mapColor(MapColor.GRAY).strength(1.5f)));
    public static final Block ROTTING_LOG = register("rotting_log",
            new RottingLogBlock(AbstractBlock.Settings.copy(Blocks.OAK_LOG).mapColor(MapColor.BROWN)
                    .strength(0.8f).sounds(BlockSoundGroup.WOOD)));
    public static final Block SENESCENT_LEAVES = register("senescent_leaves",
            new SenescentLeavesBlock(AbstractBlock.Settings.copy(Blocks.OAK_LEAVES).mapColor(MapColor.BROWN)));

    private static Block register(String name, Block block) {
        Identifier id = Identifier.of(LivingCanopy.MOD_ID, name);
        Block b = Registry.register(Registries.BLOCK, id, block);
        Registry.register(Registries.ITEM, id, new BlockItem(b, new Item.Settings()));
        return b;
    }

    /** Touching this method forces class init (and therefore registration). */
    public static void init() {}
}
