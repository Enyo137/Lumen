package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import org.enyo.lumen.client.render.LegacyRenderArea;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Original packs render within the intersection of differently sized attachments, as OpenGL framebuffers do. */
@Mixin(FrontendCommandEncoder.class)
abstract class LegacyAttachmentExtentMixin {
    @WrapOperation(method="createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;",at=@At(value="INVOKE",target="Lcom/mojang/renderpearl/api/textures/GpuTextureView;getWidth(I)I"))
    private int lumen$width(GpuTextureView view,int mip,Operation<Integer> original){return LegacyRenderArea.validationExtent(view,mip,true);}
    @WrapOperation(method="createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;",at=@At(value="INVOKE",target="Lcom/mojang/renderpearl/api/textures/GpuTextureView;getHeight(I)I"))
    private int lumen$height(GpuTextureView view,int mip,Operation<Integer> original){return LegacyRenderArea.validationExtent(view,mip,false);}
}
