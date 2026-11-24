package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.enyo.lumen.client.LumenShaderManager;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Integrates Sodium terrain submission with Lumen's shader passes. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public abstract class SodiumTerrainMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;getTarget()Lcom/mojang/blaze3d/pipeline/RenderTarget;"), require = 2)
    private com.mojang.blaze3d.pipeline.RenderTarget lumen$shadowTarget(
            net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass terrain,
            Operation<com.mojang.blaze3d.pipeline.RenderTarget> original) {
        // Shadow rendering runs before the frame graph allocates the translucent
        // scene target. These views are only arguments to lumen$terrain below,
        // which replaces them with the shadow attachments before creating a pass.
        return org.enyo.lumen.client.render.ShadowRenderer.drawing != null
                ? net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget()
                : original.call(terrain);
    }

    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method="render")
    private void lumen$translucent(net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices matrices,
            net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable lists,
            net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass terrain,
            net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform camera,
            net.caffeinemc.mods.sodium.client.util.FogParameters fog,boolean cull,
            com.mojang.blaze3d.textures.GpuSampler sampler,com.mojang.blaze3d.buffers.GpuBufferSlice uniform,
            com.mojang.blaze3d.buffers.GpuBuffer offsets,Operation<Void> original) {
        var manager=LumenShaderManager.INSTANCE;
        if((manager==null||manager.activeRenderer()==null)&&org.enyo.lumen.client.render.ShadowRenderer.drawing==null){
            // Lumen inactive: Sodium's own draw, without Lumen's per-pass bookkeeping.
            original.call(matrices,lists,terrain,camera,fog,cull,sampler,uniform,offsets);
            return;
        }
        org.enyo.lumen.client.render.TranslucentHooks.draw(()->original.call(matrices,lists,terrain,camera,fog,cull,sampler,uniform,offsets),terrain.isTranslucent());
    }
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "render", at = @At(value = "FIELD", target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useBlockFaceCulling:Z"))
    private boolean lumen$shadowFaces(boolean original) {
        return org.enyo.lumen.client.render.ShadowRenderer.drawing == null && original;
    }
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;"), require = 1)
    private RenderPass lumen$terrain(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
            Optional<Vector4fc> clearColor, GpuTextureView depth, OptionalDouble clearDepth, Operation<RenderPass> original) {
        var shadow = org.enyo.lumen.client.render.ShadowRenderer.drawing;
        if (shadow != null) {
            shadow.pipeline(((SodiumShaderAccessor)this).lumen$activeProgram());
            var pass = shadow.pass(encoder);
            org.enyo.lumen.client.render.TerrainPassHooks.registerShadow(pass, shadow);
            return pass;
        }
        var manager = LumenShaderManager.INSTANCE;
        if (manager != null && manager.activeRenderer() != null) manager.prepareTerrainPipelines(java.util.List.of(((SodiumShaderAccessor)this).lumen$activeProgram()));
        var pass = manager == null ? null : manager.terrainPass(encoder, label, color, clearColor, depth, clearDepth);
        return pass == null ? original.call(encoder, label, color, clearColor, depth, clearDepth) : pass;
    }
}
