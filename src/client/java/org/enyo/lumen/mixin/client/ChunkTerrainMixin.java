package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.enyo.lumen.client.LumenShaderManager;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChunkSectionsToRender.class)
public abstract class ChunkTerrainMixin {
    /** Lumen inactive and no shadow pass drawing: vanilla terrain, without Lumen's per-group work. */
    @org.spongepowered.asm.mixin.Unique private static boolean lumen$idle(LumenShaderManager manager) {
        return (manager == null || manager.activeRenderer() == null) && org.enyo.lumen.client.render.ShadowRenderer.drawing == null;
    }
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method="renderGroup")
    private void lumen$translucent(net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup group,
            com.mojang.blaze3d.textures.GpuSampler sampler,Operation<Void> original) {
        if (lumen$idle(LumenShaderManager.INSTANCE)) { original.call(group, sampler); return; }
        org.enyo.lumen.client.render.TranslucentHooks.draw(()->original.call(group,sampler),
                java.util.Arrays.asList(group.layers()).contains(net.minecraft.client.renderer.chunk.ChunkSectionLayer.TRANSLUCENT));
    }
    @WrapOperation(method = "renderGroup", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;"))
    private RenderPass lumen$terrain(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
            Optional<Vector4fc> clearColor, GpuTextureView depth, OptionalDouble clearDepth, Operation<RenderPass> original,
            net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup group, com.mojang.blaze3d.textures.GpuSampler sampler) {
        var manager = LumenShaderManager.INSTANCE;
        if (lumen$idle(manager)) return original.call(encoder, label, color, clearColor, depth, clearDepth);
        if (manager != null) {
            manager.prepareTerrainPipelines(net.minecraft.client.Minecraft.getInstance().wireframe
                    ? java.util.List.of(net.minecraft.client.renderer.RenderPipelines.WIREFRAME)
                    : java.util.Arrays.stream(group.layers()).map(net.minecraft.client.renderer.chunk.ChunkSectionLayer::pipeline).toList());
        }
        var pass = manager == null ? null : manager.terrainPass(encoder, label, color, clearColor, depth, clearDepth);
        return pass == null ? original.call(encoder, label, color, clearColor, depth, clearDepth) : pass;
    }
}
