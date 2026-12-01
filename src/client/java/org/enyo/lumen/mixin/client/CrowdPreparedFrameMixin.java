package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.enyo.lumen.client.crowd.FrameHolder;
import org.enyo.lumen.client.crowd.InstancedPlayers;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FeatureRenderDispatcher.PreparedFrame.class)
public class CrowdPreparedFrameMixin implements FrameHolder {
    @Unique private InstancedPlayers.@Nullable Frame lumenCrowd$instances;

    @Override public InstancedPlayers.@Nullable Frame lumenCrowd$instances() { return lumenCrowd$instances; }
    @Override public void lumenCrowd$setInstances(InstancedPlayers.@Nullable Frame frame) { lumenCrowd$instances = frame; }

    @Inject(method = "executeSolid", at = @At("TAIL"))
    private void lumenCrowd$solid(CallbackInfo ci) {
        InstancedPlayers.drawSolid(lumenCrowd$instances);
    }

    @Inject(method = "executeTranslucent", at = @At(value = "INVOKE", shift = At.Shift.AFTER, ordinal = 1,
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executePhase(Lnet/minecraft/client/renderer/feature/phase/FeatureRenderPhase;Lnet/minecraft/client/renderer/feature/FeatureFrameContext;)V"))
    private void lumenCrowd$translucent(CallbackInfo ci) {
        InstancedPlayers.drawTranslucent(lumenCrowd$instances);
    }

    @Inject(method = "executeTranslucent", at = @At("TAIL"))
    private void lumenCrowd$translucentFallback(CallbackInfo ci) {
        InstancedPlayers.drawTranslucent(lumenCrowd$instances);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void lumenCrowd$close(CallbackInfo ci) { lumenCrowd$instances = null; }
}
