package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.*;
import java.nio.LongBuffer;
import org.enyo.lumen.client.render.ComputeGraph;
import org.enyo.lumen.client.render.LegacyMeshAttributes;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VulkanRenderPipeline.class)
public abstract class VulkanStoragePipelineMixin {
    @WrapOperation(method="compile",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;pSetLayouts(Ljava/nio/LongBuffer;)Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;"))
    private static VkPipelineLayoutCreateInfo lumen$layout(VkPipelineLayoutCreateInfo info,LongBuffer layouts,Operation<VkPipelineLayoutCreateInfo> original,
            VulkanDevice device,VulkanBindGroupLayout layout,RenderPipeline pipeline,long vertex,long fragment) {
        var graph=ComputeGraph.graphics(pipeline);
        return original.call(info,graph==null?layouts:LegacyMeshAttributes.needed(pipeline)?MemoryStack.stackGet().longs(layout.handle(),graph.layout(),graph.meshLayout()):MemoryStack.stackGet().longs(layout.handle(),graph.layout()));
    }
    @WrapOperation(method="compile",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VK12;vkCreatePipelineLayout(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"))
    private static int lumen$meshPushConstants(org.lwjgl.vulkan.VkDevice vkDevice,VkPipelineLayoutCreateInfo info,org.lwjgl.vulkan.VkAllocationCallbacks allocator,LongBuffer pointer,Operation<Integer> original,
            VulkanDevice device,VulkanBindGroupLayout layout,RenderPipeline pipeline,long vertex,long fragment){
        if(LegacyMeshAttributes.needed(pipeline)){
            var ranges=org.lwjgl.vulkan.VkPushConstantRange.calloc(1,MemoryStack.stackGet());
            int stages=LegacyMeshAttributes.sodium(pipeline)?org.lwjgl.vulkan.VK12.VK_SHADER_STAGE_ALL:org.lwjgl.vulkan.VK12.VK_SHADER_STAGE_VERTEX_BIT;
            ranges.stageFlags(stages).offset(0).size(80);info.pPushConstantRanges(ranges);
        }
        return original.call(vkDevice,info,allocator,pointer);
    }
}
