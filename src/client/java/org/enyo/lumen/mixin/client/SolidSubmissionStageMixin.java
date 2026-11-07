package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import org.enyo.lumen.client.render.GeometryHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SimpleFeatureRenderPhase.class)
public abstract class SolidSubmissionStageMixin {
    @Inject(method = "submit", at = @At("HEAD"))
    private void lumen$tag(SubmitNode submit, CallbackInfo ci) { GeometryHooks.submitted(submit); org.enyo.lumen.client.crowd.CrowdLod.submitted(submit); }
}
