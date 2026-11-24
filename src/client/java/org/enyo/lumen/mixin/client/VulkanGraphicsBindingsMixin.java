package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.vulkan.VulkanBindGroupLayout;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VulkanBindGroupLayout.class)
public abstract class VulkanGraphicsBindingsMixin {
    @WrapOperation(method="create",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VkDescriptorSetLayoutBinding;stageFlags(I)Lorg/lwjgl/vulkan/VkDescriptorSetLayoutBinding;"))
    private static VkDescriptorSetLayoutBinding lumen$allGraphics(VkDescriptorSetLayoutBinding binding,int flags,Operation<VkDescriptorSetLayoutBinding> original){return original.call(binding,org.lwjgl.vulkan.VK12.VK_SHADER_STAGE_ALL_GRAPHICS);}
}
