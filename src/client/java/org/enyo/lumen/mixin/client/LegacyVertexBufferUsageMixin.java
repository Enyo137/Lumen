package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VulkanConst.class)
public abstract class LegacyVertexBufferUsageMixin {
    @Inject(method="textureUsageToVk",at=@At("RETURN"),cancellable=true)
    private static void lumen$colorImageStorage(int usage,com.mojang.renderpearl.api.GpuFormat format,CallbackInfoReturnable<Integer> result){
        if((usage&(1<<20))!=0)result.setReturnValue(result.getReturnValue()|org.lwjgl.vulkan.VK12.VK_IMAGE_USAGE_STORAGE_BIT);
    }
    @Inject(method="bufferUsageToVk",at=@At("RETURN"),cancellable=true)
    private static void lumen$meshStorage(int usage,CallbackInfoReturnable<Integer> result){
        if((usage&GpuBuffer.USAGE_VERTEX)!=0)result.setReturnValue(result.getReturnValue()|org.lwjgl.vulkan.VK12.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
    }
}
