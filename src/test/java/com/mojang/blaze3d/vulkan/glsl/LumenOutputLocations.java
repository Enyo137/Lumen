package com.mojang.blaze3d.vulkan.glsl;

/** Test shim: 26.3 keeps authored output locations, so restoring them is no longer a separate step. */
public final class LumenOutputLocations {
    private LumenOutputLocations(){}
    public static void restore(IntermediaryShaderModule module,String source){}
}
