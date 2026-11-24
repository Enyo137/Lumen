package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.vulkan.VulkanDevice;
import org.enyo.lumen.client.diagnostics.StutterDiagnostics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pipeline (shader) compiles on the render thread, a classic first-time-seen stutter, for {@link StutterDiagnostics}. */
@Mixin(VulkanDevice.class)
public abstract class StutterEventsMixin {
    @Inject(method = "compilePipeline", at = @At("HEAD"))
    private void lumenStutter$compile(CallbackInfoReturnable<?> cir) { StutterDiagnostics.pipelineCompileStart(); }

    @Inject(method = "compilePipeline", at = @At("RETURN"))
    private void lumenStutter$compiled(CallbackInfoReturnable<?> cir) { StutterDiagnostics.pipelineCompileEnd(); }
}
