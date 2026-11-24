package com.mojang.blaze3d.vulkan.glsl;

/** Storage descriptors retain set 1 rather than entering the native set-0 rebinder. */
public final class LumenStorageReflection {
    private LumenStorageReflection() { }
    public static void separate(IntermediaryShaderModule module) {
        module.samplers().removeIf(sampler->sampler.name().startsWith("LumenVolume_"));
        module.uniformBuffers().removeIf(buffer->buffer.name().equals("LumenVoxel"));
    }
}
