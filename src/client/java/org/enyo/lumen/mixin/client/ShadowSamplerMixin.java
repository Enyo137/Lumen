package org.enyo.lumen.mixin.client;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import org.lwjgl.vulkan.*;
import java.nio.LongBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
@Mixin(VulkanGpuSampler.class)
public abstract class ShadowSamplerMixin {
    @WrapOperation(method="<init>",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VK12;vkCreateSampler(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/vulkan/VkSamplerCreateInfo;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"))
    private int lumen$compare(VkDevice device,VkSamplerCreateInfo info,VkAllocationCallbacks allocator,LongBuffer pointer,Operation<Integer> original){
        if(org.enyo.lumen.client.render.ShadowComparisonSampler.creating())info.compareEnable(true).compareOp(VK12.VK_COMPARE_OP_LESS_OR_EQUAL);
        return original.call(device,info,allocator,pointer);
    }
}