package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.enyo.lumen.client.crowd.CrowdCollisions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The interpolation collision test through {@link CrowdCollisions} (exact; skips the entity scan when it can't find anything). */
@Mixin(InterpolationHandler.class)
public abstract class CrowdCollisionMixin {
    @WrapOperation(method = "interpolate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean lumenCrowd$noCollision(Level level, Entity entity, AABB box, Operation<Boolean> original) {
        int fast = CrowdCollisions.noCollision(level, entity, box);
        return fast < 0 ? original.call(level, entity, box) : fast == 1;
    }
}
