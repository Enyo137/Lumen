package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import org.enyo.lumen.client.dev.GpuPassTimings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Each Sodium terrain layer group as a {@link GpuPassTimings} section. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class GpuTimingsSodiumMixin {
    @Inject(method = "drawChunkLayer", at = @At("HEAD"), require = 0)
    private void lumenGpu$terrain(ChunkSectionLayerGroup group, net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices matrices,
            double x, double y, double z, com.mojang.blaze3d.textures.GpuSampler sampler, CallbackInfo ci) {
        if (GpuPassTimings.ENABLED) GpuPassTimings.push("terrain " + group.name().toLowerCase(java.util.Locale.ROOT));
    }

    @Inject(method = "drawChunkLayer", at = @At("RETURN"), require = 0)
    private void lumenGpu$terrainEnd(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.pop(); }
}
