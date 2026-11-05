package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Holder;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import org.enyo.lumen.client.crowd.CrowdAttributeCache;
import org.enyo.lumen.client.crowd.CrowdOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Name tag extraction looks up two attribute instances per entity per frame through the entity's
 * hash map. AttributeMap never removes or replaces an instance, so the same instance is cached on
 * the entity; its value is still read live through getValue().
 */
@Mixin(LivingEntityRenderer.class)
public class CrowdNameTagAttributeMixin {
    @WrapOperation(method = "extractNameTags(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getAttribute(Lnet/minecraft/core/Holder;)Lnet/minecraft/world/entity/ai/attributes/AttributeInstance;"))
    private AttributeInstance lumenCrowd$cached(LivingEntity entity, Holder<Attribute> attribute, Operation<AttributeInstance> original) {
        if (!CrowdOptions.ATTRIBUTE_CACHE) return original.call(entity, attribute);
        return ((CrowdAttributeCache) entity).lumenCrowd$attribute(attribute, original);
    }
}
