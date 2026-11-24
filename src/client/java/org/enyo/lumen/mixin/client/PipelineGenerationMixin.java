package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.systems.GpuDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Resource reloads drop every compiled pipeline; Lumen's explicitly sourced pipelines resolve again. */
@Mixin(GpuDevice.class)
public abstract class PipelineGenerationMixin {
    @Inject(method = "clearPipelineCache", at = @At("HEAD"))
    private void lumen$cleared(CallbackInfo ci) { org.enyo.lumen.client.render.PackProofPipelines.cacheCleared(); }
}
