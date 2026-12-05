package com.livingcanopy.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.PillarBlock;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;

/** Fallen log. DECAY (0-3) is advanced by the lifecycle manager, never by random ticks. */
public class RottingLogBlock extends PillarBlock {
    public static final MapCodec<RottingLogBlock> CODEC = createCodec(RottingLogBlock::new);
    public static final IntProperty DECAY = IntProperty.of("decay", 0, 3);

    public RottingLogBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(DECAY, 0));
    }

    @Override
    public MapCodec<RottingLogBlock> getCodec() { return CODEC; }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(DECAY);
    }
}
