package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import org.enyo.lumen.client.render.LegacyTerrainStamp;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(BufferBuilder.class)
public abstract class LegacyTerrainLightStampMixin {
    @Shadow private boolean blockFormat;
    // Preserve all eight light bits, including interpolated AO values. Vulkan shaders mask the metadata bytes.
    @ModifyVariable(method="addVertex(FFFIFFIIFFF)V",at=@At("HEAD"),argsOnly=true,ordinal=2)
    private int lumen$sourceState(int light){return blockFormat?LegacyTerrainStamp.stampLight(light):light;}
}
