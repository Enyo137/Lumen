package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import org.enyo.lumen.client.render.RawTextureUpload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(VulkanGpuTexture.class)
public abstract class VulkanRawTextureMixin {
    @ModifyArg(method="<init>",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VkImageCreateInfo;imageType(I)Lorg/lwjgl/vulkan/VkImageCreateInfo;"),index=0)
    private int lumen$dimension(int original){var spec=RawTextureUpload.creating();return spec==null?original:spec.dimensions()-1;}
    @ModifyArgs(method="<init>",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VkExtent3D;set(III)Lorg/lwjgl/vulkan/VkExtent3D;"))
    private void lumen$extent(Args args){var spec=RawTextureUpload.creating();if(spec!=null)args.set(2,spec.depth());}
}
