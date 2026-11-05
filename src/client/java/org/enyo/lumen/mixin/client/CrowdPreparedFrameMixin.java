package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.commands.RenderPass;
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
    private void lumenCrowd$solid(RenderPass renderPass, CallbackInfo ci) {
        InstancedPlayers.drawSolid(lumenCrowd$instances, renderPass);
    }

    // Right after the first translucent-model phase: instanced translucent players join the
    // translucent models, sorted back to front among themselves.
    @Inject(method = "executeTranslucent", at = @At(value = "INVOKE", shift = At.Shift.AFTER, ordinal = 1,
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executePhase(Lnet/minecraft/client/renderer/feature/phase/FeatureRenderPhase;Lnet/minecraft/client/renderer/feature/FeatureFrameContext;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
    private void lumenCrowd$translucent(RenderPass renderPass, CallbackInfo ci) {
        InstancedPlayers.drawTranslucent(lumenCrowd$instances, renderPass);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void lumenCrowd$close(CallbackInfo ci) { lumenCrowd$instances = null; }
}
