package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import org.enyo.lumen.client.render.TerrainPassHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderPass.class)
public abstract class TerrainRenderPassMixin {
    @ModifyVariable(method = "setPipeline", at = @At("HEAD"), argsOnly = true)
    private RenderPipeline lumen$terrainPipeline(RenderPipeline original) {
        // Nothing registered: skip the per-pass lookups; a Lumen-tagged pipeline still falls back to its native one.
        if (!TerrainPassHooks.interceptsPipelines()) return org.enyo.lumen.client.render.GeometryHooks.nativePipeline(original);
        return TerrainPassHooks.pipeline((RenderPass)(Object)this, original);
    }
    @Inject(method = "close", at = @At("RETURN"))
    private void lumen$close(CallbackInfo ci) { TerrainPassHooks.closed((RenderPass)(Object)this); }
}
