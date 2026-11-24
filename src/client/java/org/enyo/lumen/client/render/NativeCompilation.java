package org.enyo.lumen.client.render;
import com.mojang.blaze3d.systems.RenderSystem;
import org.enyo.lumen.mixin.client.GpuDeviceAccessor;
/** Native cache clears retire shader modules; a successful compile is reusable only within that epoch. */
final class NativeCompilation {
    private Object device;
    private long generation=Long.MIN_VALUE;
    boolean valid(){
        var current=RenderSystem.tryGetDevice();
        return current!=null&&current==device&&((GpuDeviceAccessor)current).lumen$getBackend() instanceof NativePipelineCache cache&&cache.lumen$generation()==generation;
    }
    void compiled(){
        device=RenderSystem.getDevice();
        var backend=((GpuDeviceAccessor)device).lumen$getBackend();
        generation=backend instanceof NativePipelineCache cache?cache.lumen$generation():Long.MIN_VALUE;
    }
}
