package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.GpuTextureView;
import org.enyo.lumen.client.render.LegacyRenderArea;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CommandEncoder.class)
abstract class LegacyAttachmentExtentMixin {
    @WrapOperation(method="createRenderPass(Lcom/mojang/blaze3d/systems/RenderPassDescriptor;)Lcom/mojang/blaze3d/systems/RenderPass;",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/textures/GpuTextureView;getWidth(I)I"))
    private int lumen$width(GpuTextureView view,int mip,Operation<Integer> original){return LegacyRenderArea.validationExtent(view,mip,true);}
    @WrapOperation(method="createRenderPass(Lcom/mojang/blaze3d/systems/RenderPassDescriptor;)Lcom/mojang/blaze3d/systems/RenderPass;",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/textures/GpuTextureView;getHeight(I)I"))
    private int lumen$height(GpuTextureView view,int mip,Operation<Integer> original){return LegacyRenderArea.validationExtent(view,mip,false);}
}
