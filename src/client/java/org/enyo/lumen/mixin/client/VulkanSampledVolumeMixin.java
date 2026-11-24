package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.VulkanBindGroupLayout;
import com.mojang.blaze3d.vulkan.glsl.*;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 1D/3D sampled images use the same combined-image descriptor as native 2D samplers. */
@Mixin(GlslCompiler.class)
public abstract class VulkanSampledVolumeMixin {
    @ModifyExpressionValue(method="addToBindGroup",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/vulkan/glsl/SpvSampler;dimensions()I",ordinal=1))
    private static int lumen$sampledDimensions(int original,List<VulkanBindGroupLayout.Entry> entries,IntermediaryShaderModule shader,RenderPipeline pipeline){
        return (original==0||original==2)&&(pipeline.getLocation().getNamespace().equals("lumen")||org.enyo.lumen.client.render.ComputeGraph.graphics(pipeline)!=null)?1:original;
    }
}
