package org.enyo.lumen.mixin.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import org.enyo.lumen.client.crowd.InstancedPlayers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Takes instanceable item submits (held swords and the like) out of a group; they are drawn
 * instanced after the solid phase. Everything else is prepared by vanilla, in its original order.
 */
@Mixin(ItemFeatureRenderer.class)
public abstract class CrowdItemFeatureRendererMixin {
    @Shadow private void prepareSubmit(ItemFeatureRenderer.Submit submit, boolean foil) { throw new AssertionError(); }

    @Inject(method = "buildGroup", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$buildGroup(FeatureFrameContext context, List<ItemFeatureRenderer.Submit> submits, CallbackInfo ci) {
        if (!InstancedPlayers.enabled()) return;
        List<ItemFeatureRenderer.Submit> kept = null;
        for (int i = 0; i < submits.size(); i++) {
            ItemFeatureRenderer.Submit s = submits.get(i);
            if (InstancedPlayers.tryAcceptItem(s)) {
                if (kept == null) kept = new ArrayList<>(submits.subList(0, i));
            } else {
                if (org.enyo.lumen.client.crowd.CrowdDiagnostics.on) org.enyo.lumen.client.crowd.CrowdDiagnostics.rejectedItem(s);
                if (kept != null) kept.add(s);
            }
        }
        if (kept == null) return; // nothing instanced: fully vanilla
        ci.cancel();
        // As vanilla: every main (or outline) submit, then every foil (glint) submit.
        for (ItemFeatureRenderer.Submit s : kept) prepareSubmit(s, false);
        for (ItemFeatureRenderer.Submit s : kept) prepareSubmit(s, true);
    }
}
