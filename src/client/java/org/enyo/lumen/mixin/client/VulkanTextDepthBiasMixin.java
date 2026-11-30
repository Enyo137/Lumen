package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import net.minecraft.client.renderer.RenderPipelines;
import org.lwjgl.vulkan.VkPipelineRasterizationStateCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VulkanRenderPipeline.class)
public abstract class VulkanTextDepthBiasMixin {
    @Unique
    private static boolean lumen$isPolygonOffsetText(RenderPipeline pipeline) {
        return pipeline == RenderPipelines.TEXT_POLYGON_OFFSET
                || pipeline == RenderPipelines.TEXT_GRAYSCALE_POLYGON_OFFSET;
    }

    @WrapOperation(method = "compile", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/vulkan/VkPipelineRasterizationStateCreateInfo;depthBiasConstantFactor(F)Lorg/lwjgl/vulkan/VkPipelineRasterizationStateCreateInfo;"))
    private static VkPipelineRasterizationStateCreateInfo lumen$textDepthBiasConstant(
            VkPipelineRasterizationStateCreateInfo info, float value, Operation<VkPipelineRasterizationStateCreateInfo> original,
            @Local(argsOnly = true) RenderPipeline pipeline) {
        return original.call(info, lumen$isPolygonOffsetText(pipeline) ? Math.max(value, 128.0f) : value);
    }

    @WrapOperation(method = "compile", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/vulkan/VkPipelineRasterizationStateCreateInfo;depthBiasSlopeFactor(F)Lorg/lwjgl/vulkan/VkPipelineRasterizationStateCreateInfo;"))
    private static VkPipelineRasterizationStateCreateInfo lumen$textDepthBiasSlope(
            VkPipelineRasterizationStateCreateInfo info, float value, Operation<VkPipelineRasterizationStateCreateInfo> original,
            @Local(argsOnly = true) RenderPipeline pipeline) {
        // Keep the slope term small: it grows with the viewing angle, and at 4x it pulled sign and
        // text-display text through block edges in front of it at grazing angles.
        return original.call(info, lumen$isPolygonOffsetText(pipeline) ? Math.max(value, 1.5f) : value);
    }
}
