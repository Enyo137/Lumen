package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.enyo.lumen.client.render.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(QuadParticleGroup.class)
abstract class QuadParticleDistanceMixin {
    @WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/particle/SingleQuadParticle;extract(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState;Lnet/minecraft/client/Camera;F)V"))
    private boolean lumen$withinRenderDistance(SingleQuadParticle particle, QuadParticleRenderState state,
                                               Camera camera, float partialTick) {
        if (!ParticleOptions.OPTIMIZE) return true;
        int distance = ParticleOptions.distance();
        if (distance == 0) return true;
        var position = camera.position();
        var bounds = particle.getBoundingBox();
        // Keep large particles when any part of their bounds intersects the range.
        double x = Math.max(0, Math.max(bounds.minX - position.x, position.x - bounds.maxX));
        double y = Math.max(0, Math.max(bounds.minY - position.y, position.y - bounds.maxY));
        double z = Math.max(0, Math.max(bounds.minZ - position.z, position.z - bounds.maxZ));
        return ParticleOptions.withinDistance(distance, x, y, z);
    }
}
