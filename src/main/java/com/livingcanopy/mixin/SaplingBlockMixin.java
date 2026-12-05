package com.livingcanopy.mixin;

import com.livingcanopy.config.LCConfig;
import com.livingcanopy.tree.TreeLifecycleManager;
import net.minecraft.block.BlockState;
import net.minecraft.block.SaplingBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SaplingBlock.class)
public abstract class SaplingBlockMixin {

    /** Vanilla's 1/7-per-random-tick growth is replaced by the lifecycle: just make sure the sapling is tracked. */
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void livingcanopy$takeOver(BlockState state, ServerWorld world, BlockPos pos, Random random, CallbackInfo ci) {
        if (!LCConfig.get().enabled) return;
        TreeLifecycleManager.ensureTracked(world, pos, state);
        ci.cancel();
    }

    /** Catches every way a tree appears: our own growth, bone meal, commands calling generate. */
    @Inject(method = "generate", at = @At("TAIL"))
    private void livingcanopy$afterGenerate(ServerWorld world, BlockPos pos, BlockState state, Random random, CallbackInfo ci) {
        TreeLifecycleManager.onSaplingGenerated(world, pos);
    }
}
