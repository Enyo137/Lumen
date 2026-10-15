package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.*;
import com.mojang.blaze3d.vulkan.glsl.LumenGraphicsCompiler;
import java.nio.LongBuffer;
import org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import static org.lwjgl.vulkan.VK12.*;

@Mixin(VulkanRenderPipeline.class)
public abstract class VulkanExtraStagesPipelineMixin {
    @WrapOperation(method="compile",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VK12;vkCreateGraphicsPipelines(Lorg/lwjgl/vulkan/VkDevice;JLorg/lwjgl/vulkan/VkGraphicsPipelineCreateInfo$Buffer;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"))
    private static int lumen$stages(VkDevice vkDevice,long cache,VkGraphicsPipelineCreateInfo.Buffer infos,VkAllocationCallbacks allocator,LongBuffer pointer,Operation<Integer> original,
            VulkanDevice device,VulkanBindGroupLayout layout,RenderPipeline pipeline,long vertex,long fragment){
        if(pipeline.getVertexShader().getNamespace().equals("lumen"))cache=((org.enyo.lumen.client.render.NativePipelineCache)device).lumen$driverCache();
        var extras=LumenGraphicsCompiler.pending(pipeline);if(extras.isEmpty())return original.call(vkDevice,cache,infos,allocator,pointer);
        // Both depth variants are compiled inside this stack's lifetime.
        var stack=MemoryStack.stackGet();
        for(int index=infos.position();index<infos.limit();index++){
            var info=infos.get(index);var previous=info.pStages();
            if(previous.remaining()==2){
                var stages=VkPipelineShaderStageCreateInfo.calloc(2+extras.size(),stack);
                stages.get(0).set(previous.get(0));int i=1;
                for(var extra:extras){int flag=switch(extra.stage()){case GEOMETRY->VK_SHADER_STAGE_GEOMETRY_BIT;case TESS_CONTROL->VK_SHADER_STAGE_TESSELLATION_CONTROL_BIT;case TESS_EVALUATION->VK_SHADER_STAGE_TESSELLATION_EVALUATION_BIT;default->throw new IllegalArgumentException();};
                    stages.get(i++).sType$Default().stage(flag).module(extra.module()).pName(stack.UTF8("main"));}
                stages.get(i).set(previous.get(1));info.pStages(stages);
            }
            if(extras.stream().anyMatch(extra->extra.stage()==Stage.TESS_CONTROL)){
                int points=switch(pipeline.getPrimitiveTopology()){case POINTS->1;case LINES,DEBUG_LINES,DEBUG_LINE_STRIP->2;default->3;};
                info.pInputAssemblyState().topology(VK_PRIMITIVE_TOPOLOGY_PATCH_LIST).primitiveRestartEnable(false);
                var domain=VkPipelineTessellationDomainOriginStateCreateInfo.calloc(stack).sType$Default().domainOrigin(VK_TESSELLATION_DOMAIN_ORIGIN_LOWER_LEFT);
                info.pTessellationState(VkPipelineTessellationStateCreateInfo.calloc(stack).sType$Default().patchControlPoints(points).pNext(domain));
            }
        }
        return original.call(vkDevice,cache,infos,allocator,pointer);
    }
}
