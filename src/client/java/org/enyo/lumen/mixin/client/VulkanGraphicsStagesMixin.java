package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.*;
import com.mojang.blaze3d.vulkan.glsl.*;
import org.enyo.lumen.client.render.LegacyGraphicsStages;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VulkanDevice.class)
public abstract class VulkanGraphicsStagesMixin {
    @WrapOperation(method="compilePipeline",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/vulkan/glsl/GlslCompiler;compile(Lcom/mojang/blaze3d/vulkan/VulkanDevice;Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;)Lcom/mojang/blaze3d/vulkan/glsl/GlslCompiler$CompiledModules;"))
    private GlslCompiler.CompiledModules lumen$compileStages(GlslCompiler compiler,VulkanDevice device,RenderPipeline pipeline,IntermediaryShaderModule vertex,IntermediaryShaderModule fragment,Operation<GlslCompiler.CompiledModules> original)throws ShaderCompileException{
        return LegacyGraphicsStages.registered(pipeline)?LumenGraphicsCompiler.compile(device,pipeline,vertex,fragment):original.call(compiler,device,pipeline,vertex,fragment);
    }
    @WrapOperation(method="compilePipeline",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/vulkan/VulkanRenderPipeline;compile(Lcom/mojang/blaze3d/vulkan/VulkanDevice;Lcom/mojang/blaze3d/vulkan/VulkanBindGroupLayout;Lcom/mojang/blaze3d/pipeline/RenderPipeline;JJ)Lcom/mojang/blaze3d/vulkan/VulkanRenderPipeline;"))
    private VulkanRenderPipeline lumen$releaseStages(VulkanDevice device,VulkanBindGroupLayout layout,RenderPipeline pipeline,long vertex,long fragment,Operation<VulkanRenderPipeline> original){
        try{return original.call(device,layout,pipeline,vertex,fragment);}finally{LumenGraphicsCompiler.release(device,pipeline);}
    }
}
