package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import org.enyo.lumen.client.render.NativePipelineCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VulkanRenderPipeline.class)
public abstract class VulkanPipelineOwnershipMixin {
    @Inject(method="destroy",at=@At("HEAD"),cancellable=true)
    private void lumen$release(CallbackInfo ci){
        var pipeline=(VulkanRenderPipeline)(Object)this;
        if(!((NativePipelineCache)pipeline.device()).lumen$releasePipeline(pipeline))ci.cancel();
    }
}
