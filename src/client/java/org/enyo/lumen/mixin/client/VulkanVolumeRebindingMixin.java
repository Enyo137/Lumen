package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(IntermediaryShaderModule.class)
public abstract class VulkanVolumeRebindingMixin {
    @ModifyExpressionValue(method="rebind",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/vulkan/glsl/SpvSampler;dimensions()I",ordinal=0))
    private int lumen$sampledDimensions(int original){return original==0||original==2?1:original;}
}
