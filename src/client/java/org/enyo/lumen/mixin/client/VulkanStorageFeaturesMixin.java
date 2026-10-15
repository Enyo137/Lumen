package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.vulkan.VulkanBackend;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VulkanBackend.class)
public abstract class VulkanStorageFeaturesMixin {
    @WrapOperation(method="createDevice(Ljava/util/Collection;Lcom/mojang/blaze3d/vulkan/VulkanPhysicalDevice;Ljava/util/Set;)Lorg/lwjgl/vulkan/VkDevice;",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VK12;vkCreateDevice(Lorg/lwjgl/vulkan/VkPhysicalDevice;Lorg/lwjgl/vulkan/VkDeviceCreateInfo;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Lorg/lwjgl/PointerBuffer;)I"))
    private static int lumen$storage(VkPhysicalDevice physical,VkDeviceCreateInfo info,VkAllocationCallbacks allocator,PointerBuffer pointer,Operation<Integer> original) {
        try(var stack=MemoryStack.stackPush()) {
            var supported=VkPhysicalDeviceFeatures.calloc(stack); VK12.vkGetPhysicalDeviceFeatures(physical,supported);
            var enabled=info.pEnabledFeatures();
            if(enabled!=null) {
                enabled.fragmentStoresAndAtomics(supported.fragmentStoresAndAtomics());
                enabled.vertexPipelineStoresAndAtomics(supported.vertexPipelineStoresAndAtomics());
                enabled.shaderStorageImageExtendedFormats(supported.shaderStorageImageExtendedFormats());
                enabled.independentBlend(supported.independentBlend());
                enabled.geometryShader(supported.geometryShader());
                enabled.tessellationShader(supported.tessellationShader());
            }
            return original.call(physical,info,allocator,pointer);
        }
    }
}
