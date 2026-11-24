package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.enyo.lumen.client.LumenShaderManager;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PreparedRenderType.class)
public abstract class GeometryRenderPassMixin implements org.enyo.lumen.client.render.PreparedMaterialAccess {
    @Unique private int lumen$material=-1;
    public int lumen$material(){return lumen$material;}
    public void lumen$material(int id){lumen$material=id;}
    @Shadow public abstract RenderPipeline pipeline();
    @org.spongepowered.asm.mixin.injection.Inject(method="drawFromBuffer(Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/IndexType;III)V",at=@At("HEAD"),cancellable=true)
    private void lumen$skipUnsupportedShadow(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        var shadow=org.enyo.lumen.client.render.ShadowRenderer.drawing;
        if(shadow!=null&&!shadow.owns(pipeline()))ci.cancel();
    }
    @WrapOperation(method = "drawFromBuffer(Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/IndexType;III)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;"))
    private RenderPass lumen$pass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
            Optional<Vector4fc> clearColor, GpuTextureView depth, OptionalDouble clearDepth, Operation<RenderPass> original) {
        if(org.enyo.lumen.client.render.GeometryHooks.guiRendering())return original.call(encoder,label,color,clearColor,depth,clearDepth);
        var shadow=org.enyo.lumen.client.render.ShadowRenderer.drawing;
        if(shadow!=null){var pass=shadow.pass(encoder);shadow.bindDrawMaterial(pass,lumen$material);org.enyo.lumen.client.render.TerrainPassHooks.registerGeometry(pass);return pass;}
        var manager = LumenShaderManager.INSTANCE;
        var pass = manager == null ? null : manager.geometryPass(pipeline(), encoder, label, color, clearColor, depth, clearDepth);
        if(pass!=null)manager.activeRenderer().bindDrawMaterial(pass,lumen$material);
        return pass == null ? original.call(encoder, label, color, clearColor, depth, clearDepth) : pass;
    }
}
