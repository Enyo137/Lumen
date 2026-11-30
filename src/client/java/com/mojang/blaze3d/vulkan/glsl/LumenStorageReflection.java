package com.mojang.blaze3d.vulkan.glsl;

public final class LumenStorageReflection {
    private LumenStorageReflection() { }
    public static void separate(IntermediaryShaderModule module) {
        module.samplers().removeIf(sampler->sampler.name().startsWith("LumenVolume_"));
        module.uniformBuffers().removeIf(buffer->buffer.name().equals("LumenVoxel"));
    }
}
