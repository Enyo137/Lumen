package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.feature.phase.TranslucentFeatureRenderPhase;
import net.minecraft.client.renderer.feature.submit.TranslucentSubmit;
import org.enyo.lumen.client.render.GeometryHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TranslucentFeatureRenderPhase.class)
public abstract class TranslucentSubmissionStageMixin {
    @Inject(method = "submit(Lnet/minecraft/client/renderer/feature/submit/TranslucentSubmit;)V", at = @At("HEAD"))
    private void lumen$tag(TranslucentSubmit submit, CallbackInfo ci) { GeometryHooks.submitted(submit); org.enyo.lumen.client.crowd.CrowdLod.submitted(submit); }
}
