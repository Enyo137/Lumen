package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import org.enyo.lumen.client.crowd.CrowdAttributeCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Two-slot cache of attribute instances, used only by name tag extraction (render thread). */
@Mixin(LivingEntity.class)
public class CrowdAttributeCacheMixin implements CrowdAttributeCache {
    @Unique private Holder<Attribute> lumenCrowd$keyA, lumenCrowd$keyB;
    @Unique private AttributeInstance lumenCrowd$valueA, lumenCrowd$valueB;

    @Override
    public AttributeInstance lumenCrowd$attribute(Holder<Attribute> attribute, Operation<AttributeInstance> lookup) {
        if (attribute == lumenCrowd$keyA) return lumenCrowd$valueA;
        if (attribute == lumenCrowd$keyB) return lumenCrowd$valueB;
        AttributeInstance instance = lookup.call((LivingEntity) (Object) this, attribute);
        if (instance == null) return null; // not stored by AttributeMap either; look up again next time
        if (lumenCrowd$keyA == null) { lumenCrowd$keyA = attribute; lumenCrowd$valueA = instance; }
        else if (lumenCrowd$keyB == null) { lumenCrowd$keyB = attribute; lumenCrowd$valueB = instance; }
        return instance;
    }
}
