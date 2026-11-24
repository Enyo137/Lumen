package org.enyo.lumen.mixin.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.enyo.lumen.client.dev.GpuPassTimings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Frame and first-person hand boundaries for {@link GpuPassTimings} (dev, -Dlumen.gpuTimings). */
@Mixin(GameRenderer.class)
public abstract class GpuTimingsGameRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void lumenGpu$frame(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        if (GpuPassTimings.ENABLED) GpuPassTimings.beginFrame();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void lumenGpu$frameEnd(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        if (GpuPassTimings.ENABLED) GpuPassTimings.endFrame();
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"))
    private void lumenGpu$hand(CallbackInfo ci) {
        if (GpuPassTimings.ENABLED) GpuPassTimings.push("hand");
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void lumenGpu$handEnd(CallbackInfo ci) {
        if (GpuPassTimings.ENABLED) GpuPassTimings.pop();
    }
}
