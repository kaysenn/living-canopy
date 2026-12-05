package com.livingcanopy;

import com.livingcanopy.block.SenescentLeavesBlock;
import com.livingcanopy.registry.ModBlocks;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.render.RenderLayer;

public class LivingCanopyClient implements ClientModInitializer {
    /** Yellow-green -> yellow -> orange-brown -> dark brown, indexed by DECAY 0..3. */
    private static final int[] DECAY_COLORS = {0xC9B02F, 0xD9A21B, 0xB5651D, 0x6B4423};

    @Override
    public void onInitializeClient() {
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.SENESCENT_LEAVES, RenderLayer.getCutoutMipped());
        ColorProviderRegistry.BLOCK.register(
                (state, world, pos, tintIndex) -> DECAY_COLORS[state.get(SenescentLeavesBlock.DECAY)],
                ModBlocks.SENESCENT_LEAVES);
        ColorProviderRegistry.ITEM.register((stack, tintIndex) -> DECAY_COLORS[0],
                ModBlocks.SENESCENT_LEAVES.asItem());
    }
}
