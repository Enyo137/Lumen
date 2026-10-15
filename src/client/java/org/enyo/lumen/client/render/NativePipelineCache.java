package org.enyo.lumen.client.render;

/** Implemented by Minecraft's Vulkan device: Lumen's persistent driver pipeline cache. */
public interface NativePipelineCache {
    long lumen$driverCache();
    void lumen$saveDriverCache();
}
