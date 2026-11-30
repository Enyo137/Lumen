package org.enyo.lumen.mixin.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.enyo.lumen.client.crowd.InstancedPlayers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelFeatureRenderer.class)
public abstract class CrowdModelFeatureRendererMixin {
    @Shadow private <S> void prepareModel(ModelFeatureRenderer.Submit<S> submit) { throw new AssertionError(); }

    @Inject(method = "buildGroup", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$buildGroup(FeatureFrameContext context, List<ModelFeatureRenderer.Submit<?>> submits, CallbackInfo ci) {
        if (!InstancedPlayers.enabled()) return;
        List<ModelFeatureRenderer.Submit<?>> kept = null;
        for (int i = 0; i < submits.size(); i++) {
            ModelFeatureRenderer.Submit<?> s = submits.get(i);
            if (InstancedPlayers.tryAccept(s)) {
                if (kept == null) kept = new ArrayList<>(submits.subList(0, i));
            } else {
                if (org.enyo.lumen.client.crowd.CrowdDiagnostics.on) org.enyo.lumen.client.crowd.CrowdDiagnostics.rejectedModel(s);
                if (kept != null) kept.add(s);
            }
        }
        if (kept == null) return;
        ci.cancel();
        for (ModelFeatureRenderer.Submit<?> s : kept) prepareModel(s);
    }
}
