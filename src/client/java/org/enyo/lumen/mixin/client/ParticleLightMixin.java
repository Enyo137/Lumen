package org.enyo.lumen.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import org.enyo.lumen.client.render.ParticleLightCache;
import org.enyo.lumen.client.render.ParticleOptions;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Particle.class)
abstract class ParticleLightMixin {
    @Shadow @Final protected ClientLevel level;
    @Shadow protected double x;
    @Shadow protected double y;
    @Shadow protected double z;

    @Inject(method = "getLightCoords", at = @At("HEAD"), cancellable = true)
    private void lumen$cachedLight(float partialTick, CallbackInfoReturnable<Integer> info) {
        if (!ParticleOptions.OPTIMIZE) return;
        int light = ParticleLightCache.sample(level, x, y, z);
        if (light != ParticleLightCache.UNAVAILABLE) info.setReturnValue(light);
    }
}
