package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.VulkanBindGroupLayout;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule;
import com.mojang.blaze3d.vulkan.glsl.LumenStageInterfaces;
import com.mojang.blaze3d.vulkan.glsl.LumenVertexInputs;
import com.mojang.blaze3d.vulkan.glsl.ShaderCompileException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GlslCompiler.class)
public abstract class VulkanStageLinkingMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger("lumen");

    private static final ThreadLocal<Runnable> LUMEN_RESTORE_VERTEX = new ThreadLocal<>();

    @WrapOperation(method = "compile", at = @At(value = "INVOKE", ordinal = 0, target =
            "Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;rebind(Ljava/util/List;Ljava/util/List;)V"))
    private void lumen$vertexInputsByName(IntermediaryShaderModule vertex, List<String> attributes, List<VulkanBindGroupLayout.Entry> entries,
                                          Operation<Void> original, @Local(argsOnly = true) RenderPipeline pipeline) {
        original.call(vertex, attributes, entries);
        var moved = LumenVertexInputs.byFormatIndex(vertex, attributes);
        if (!moved.isEmpty()) LOGGER.info("Lumen: {}'s vertex shader skips vertex format attributes; bound {} by name", pipeline.getLocation(), moved);
    }

    @WrapOperation(method = "compile", at = @At(value = "INVOKE", ordinal = 1, target =
            "Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;rebind(Ljava/util/List;Ljava/util/List;)V"))
    private void lumen$varyingsByName(IntermediaryShaderModule fragment, List<String> vertexOutputs, List<VulkanBindGroupLayout.Entry> entries,
                                      Operation<Void> original, @Local(argsOnly = true) RenderPipeline pipeline,
                                      @Local(argsOnly = true, ordinal = 0) IntermediaryShaderModule vertex) {
        original.call(fragment, vertexOutputs, entries);
        LUMEN_RESTORE_VERTEX.remove();

        if (LumenVertexInputs.alreadyLinked(vertex, fragment) || !LumenVertexInputs.provides(vertex, fragment)) return;
        Runnable restore = null;
        try {
            restore = LumenStageInterfaces.keepVertexOutputs(vertex);
            LumenStageInterfaces.link(List.of(vertex, fragment), List.of());
            LUMEN_RESTORE_VERTEX.set(restore);
            LOGGER.info("Lumen: {}'s fragment shader reads only some vertex outputs; linked its varyings by name", pipeline.getLocation());
        } catch (ShaderCompileException | RuntimeException e) {
            if (restore != null) restore.run();
            LOGGER.warn("Lumen: couldn't link {}'s shader stages by name; keeping Minecraft's linking", pipeline.getLocation(), e);
        }
    }

    @WrapOperation(method = "compile", at = @At(value = "INVOKE", ordinal = 0, target =
            "Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;createVulkanShaderModule(Lcom/mojang/blaze3d/vulkan/VulkanDevice;)J"))
    private long lumen$restoreSharedVertex(IntermediaryShaderModule vertex, VulkanDevice device, Operation<Long> original) {
        Runnable restore = LUMEN_RESTORE_VERTEX.get();
        LUMEN_RESTORE_VERTEX.remove();
        try {
            return original.call(vertex, device);
        } finally {
            if (restore != null) restore.run();
        }
    }
}
