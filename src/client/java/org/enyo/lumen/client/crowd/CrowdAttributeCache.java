package org.enyo.lumen.client.crowd;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;

public interface CrowdAttributeCache {
    AttributeInstance lumenCrowd$attribute(Holder<Attribute> attribute, Operation<AttributeInstance> lookup);
}
