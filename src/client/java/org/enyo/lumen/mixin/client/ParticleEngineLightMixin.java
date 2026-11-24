package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import org.enyo.lumen.client.render.ParticleLightCache;
import org.enyo.lumen.client.render.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ParticleEngine.class)
abstract class ParticleEngineLightMixin {
    @Shadow protected ClientLevel level;

    @WrapMethod(method = "extract")
    private void lumen$extract(ParticlesRenderState state, Frustum frustum, Camera camera, float partialTick,
                               Operation<Void> original) {
        ParticleLightCache cache = ParticleOptions.OPTIMIZE ? ParticleLightCache.begin(level) : null;
        try {
            original.call(state, frustum, camera, partialTick);
        } finally {
            if (cache != null) cache.end();
        }
    }
}
