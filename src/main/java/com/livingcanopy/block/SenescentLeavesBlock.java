package com.livingcanopy.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;

/**
 * One generic dying-leaf block for every species. Extends LeavesBlock so vanilla decay and
 * distance rules still work; colour comes from the client tint provider keyed on DECAY.
 */
public class SenescentLeavesBlock extends LeavesBlock {
    public static final MapCodec<SenescentLeavesBlock> CODEC = createCodec(SenescentLeavesBlock::new);
    public static final IntProperty DECAY = IntProperty.of("decay", 0, 3);

    public SenescentLeavesBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(DECAY, 0));
    }

    @Override
    public MapCodec<SenescentLeavesBlock> getCodec() { return CODEC; }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(DECAY);
    }
}
