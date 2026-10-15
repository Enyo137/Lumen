package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import org.enyo.lumen.client.render.RawTextureUpload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(VulkanGpuTextureView.class)
public abstract class VulkanRawTextureViewMixin {
    @ModifyArg(method="<init>",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VkImageViewCreateInfo;viewType(I)Lorg/lwjgl/vulkan/VkImageViewCreateInfo;"),index=0)
    private int lumen$dimension(int original){var spec=RawTextureUpload.creating();return spec==null?original:spec.dimensions()-1;}
}
