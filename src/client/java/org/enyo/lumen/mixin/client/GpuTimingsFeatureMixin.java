package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.enyo.lumen.client.dev.GpuPassTimings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Entity, block-entity and particle feature phases as {@link GpuPassTimings} sections. */
@Mixin(FeatureRenderDispatcher.PreparedFrame.class)
public abstract class GpuTimingsFeatureMixin {
    @Inject(method = "executeSolid", at = @At("HEAD")) private void lumenGpu$solid(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.push("features solid"); }
    @Inject(method = "executeTranslucent", at = @At("HEAD")) private void lumenGpu$translucent(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.push("features translucent"); }
    @Inject(method = "executeOutline", at = @At("HEAD")) private void lumenGpu$outline(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.push("features outline"); }
    @Inject(method = "executeTranslucentAfterTerrain", at = @At("HEAD")) private void lumenGpu$after(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.push("features translucent after terrain"); }
    @Inject(method = "executeAlwaysOnTop", at = @At("HEAD")) private void lumenGpu$top(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.push("features always on top"); }

    @Inject(method = {"executeSolid", "executeTranslucent", "executeOutline", "executeTranslucentAfterTerrain", "executeAlwaysOnTop"}, at = @At("RETURN"))
    private void lumenGpu$end(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.pop(); }
}
