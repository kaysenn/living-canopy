package com.livingcanopy.mixin;

import com.livingcanopy.tree.SeedDispersal;
import net.minecraft.entity.ItemEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
public abstract class ItemEntityMixin {
    @Shadow private int itemAge;

    /** Cheap gate: server only, after ~5 s on the ground, once per second. Everything else lives in SeedDispersal. */
    @Inject(method = "tick", at = @At("TAIL"))
    private void livingcanopy$germinate(CallbackInfo ci) {
        ItemEntity self = (ItemEntity) (Object) this;
        if (itemAge < 100 || itemAge % 20 != 0) return;
        if (self.getWorld() instanceof ServerWorld sw) SeedDispersal.tryGerminate(sw, self);
    }
}
