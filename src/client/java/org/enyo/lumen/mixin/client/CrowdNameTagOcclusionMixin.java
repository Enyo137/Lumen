package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.enyo.lumen.client.crowd.NameTagOcclusion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Player bodies hide see-through name tags behind them: see {@link NameTagOcclusion}. Minecraft
 * 26.2 draws see-through tags in their own phase of executeTranslucent (shadows, translucent
 * models, see-through name tags, ...); the player depth is drawn just before that phase.
 */
@Mixin(FeatureRenderDispatcher.PreparedFrame.class)
public abstract class CrowdNameTagOcclusionMixin {
    private static final String PHASE = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executePhase(Lnet/minecraft/client/renderer/feature/phase/FeatureRenderPhase;Lnet/minecraft/client/renderer/feature/FeatureFrameContext;)V";

    @Inject(method = "executeTranslucent", at = @At(value = "INVOKE", ordinal = 2, target = PHASE))
    private void lumenCrowd$playerDepth(CallbackInfo ci) {
        NameTagOcclusion.prepare((FeatureRenderDispatcher.PreparedFrame) (Object) this, Minecraft.getInstance().gameRenderer.mainRenderTarget());
    }

    @Inject(method = "executeTranslucent", at = @At(value = "INVOKE", ordinal = 2, shift = At.Shift.AFTER, target = PHASE))
    private void lumenCrowd$finish(CallbackInfo ci) {
        NameTagOcclusion.finish();
    }
}
