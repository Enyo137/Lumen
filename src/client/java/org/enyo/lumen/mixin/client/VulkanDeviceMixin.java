package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import org.enyo.lumen.client.render.DriverPipelineCache;
import org.enyo.lumen.client.render.NativePipelineCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The device owns Lumen's driver pipeline cache so it is saved and destroyed with the device. */
@Mixin(VulkanDevice.class)
public abstract class VulkanDeviceMixin implements NativePipelineCache {
    @Unique private DriverPipelineCache lumen$driver;
    @Override public synchronized long lumen$driverCache(){if(lumen$driver==null)lumen$driver=new DriverPipelineCache((VulkanDevice)(Object)this);return lumen$driver.handle();}
    @Override public synchronized void lumen$saveDriverCache(){if(lumen$driver!=null)lumen$driver.save();}
    @Inject(method="close",at=@At("HEAD"))
    private void lumen$retireTerrainQueryPipeline(CallbackInfo ci){org.enyo.lumen.client.render.TerrainOcclusion.retirePipeline();}
    @Inject(method="close",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VK12;vkDestroyDevice(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/vulkan/VkAllocationCallbacks;)V"))
    private synchronized void lumen$closeDriver(CallbackInfo ci){org.enyo.lumen.client.render.TerrainOcclusion.close();if(lumen$driver!=null){lumen$driver.close();lumen$driver=null;}}
}
