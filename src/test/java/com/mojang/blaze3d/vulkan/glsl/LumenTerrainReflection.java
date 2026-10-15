package com.mojang.blaze3d.vulkan.glsl;

import java.util.Set;
import org.enyo.lumen.client.render.ShaderReflection;

/** Test shim for the moved fragment-interface reflection. */
public final class LumenTerrainReflection {
    private LumenTerrainReflection(){}
    public static Set<String> inputs(String source,int outputCount){return ShaderReflection.inputs(source,outputCount);}
    public static Set<String> inputs(String source,int outputCount,Set<String> allowed){return ShaderReflection.inputs(source,outputCount,allowed);}
}
