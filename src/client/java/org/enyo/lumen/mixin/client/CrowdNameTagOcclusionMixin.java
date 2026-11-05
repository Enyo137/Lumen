package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.enyo.lumen.client.crowd.NameTagOcclusion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player bodies hide see-through name tags behind them: see {@link NameTagOcclusion}. */
@Mixin(LevelRenderer.class)
public abstract class CrowdNameTagOcclusionMixin {
    @Inject(method = "executeSeeThrough", at = @At("HEAD"))
    private void lumenCrowd$playerDepth(FeatureRenderDispatcher.PreparedFrame featureFrame, RenderTarget mainTarget, CallbackInfo ci) {
        NameTagOcclusion.prepare(featureFrame, mainTarget);
    }

    @ModifyArg(method = "executeSeeThrough", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeSeeThrough(Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
    private RenderPass lumenCrowd$occludingPass(RenderPass renderPass) {
        return NameTagOcclusion.wrap(renderPass);
    }

    @Inject(method = "executeSeeThrough", at = @At("TAIL"))
    private void lumenCrowd$finish(FeatureRenderDispatcher.PreparedFrame featureFrame, RenderTarget mainTarget, CallbackInfo ci) {
        NameTagOcclusion.finish();
    }
}
