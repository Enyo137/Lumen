package com.mojang.blaze3d.vulkan.glsl;

import com.mojang.renderpearl.util.ShaderCompileException;
import net.minecraft.client.renderer.ShaderDefines;
import org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage;
import org.enyo.lumen.client.render.LumenShaderCompiler;

/** Test shim: any graphics stage through the Lumen compiler. */
public final class LumenGraphicsCompiler {
    private LumenGraphicsCompiler(){}
    public static IntermediaryShaderModule parse(String name,String source,Stage stage)throws ShaderCompileException{
        return new IntermediaryShaderModule(LumenShaderCompiler.compile(name,source,stage,ShaderDefines.EMPTY,java.util.Map.of()));
    }
}
