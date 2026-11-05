package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.enyo.lumen.client.crowd.FrameHolder;
import org.enyo.lumen.client.crowd.InstancedPlayers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FeatureRenderDispatcher.class)
public class CrowdFeatureDispatcherMixin {
    @Shadow @Final private FeatureRenderDispatcher.PreparedFrame preparedFrame;

    @Inject(method = "prepareFrameWithContext", at = @At("HEAD"))
    private void lumenCrowd$begin(FeatureFrameContext context, SubmitNodeStorage storage, CallbackInfoReturnable<FeatureRenderDispatcher.PreparedFrame> cir) {
        InstancedPlayers.beginPrepare();
    }

    // After every group is prepared, before the shared vertex buffer upload: still outside any pass.
    @Inject(method = "prepareFrameWithContext", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/StagedVertexBuffer;upload()V"))
    private void lumenCrowd$finish(FeatureFrameContext context, SubmitNodeStorage storage, CallbackInfoReturnable<FeatureRenderDispatcher.PreparedFrame> cir) {
        ((FrameHolder) preparedFrame).lumenCrowd$setInstances(InstancedPlayers.finishPrepare());
    }
}
