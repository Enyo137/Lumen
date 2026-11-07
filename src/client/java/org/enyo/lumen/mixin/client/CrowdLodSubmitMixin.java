package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.enyo.lumen.client.crowd.CrowdLod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Crowd LOD: a replay marker is not submitted (its stored instances are drawn instead), and the
 * submits of a LOD player being updated are attributed to it so they can be stored.
 */
@Mixin(EntityRenderDispatcher.class)
public class CrowdLodSubmitMixin {
    @Inject(method = "submit", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$begin(EntityRenderState state, CameraRenderState camera, double x, double y, double z,
            PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
        if (CrowdLod.beginSubmit(state, x, y, z)) {
            if (state instanceof CrowdLod.Marker marker) CrowdLod.submitReplayTag((EntityRenderDispatcher) (Object) this, marker, camera, x, y, z, poseStack, collector);
            ci.cancel();
        }
    }

    @Inject(method = "submit", at = @At("RETURN"))
    private void lumenCrowd$end(EntityRenderState state, CameraRenderState camera, double x, double y, double z,
            PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
        CrowdLod.endSubmit();
    }
}
