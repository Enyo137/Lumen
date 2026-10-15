package org.enyo.lumen.mixin.client;
import com.mojang.renderpearl.backend.api.GpuDeviceBackend;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
/** RenderSystem's device is a FrontendGpuDevice in 26.3; the Vulkan device is its backend. */
@Mixin(FrontendGpuDevice.class)
public interface GpuDeviceAccessor {
    @Accessor("backend") GpuDeviceBackend lumen$getBackend();
}
