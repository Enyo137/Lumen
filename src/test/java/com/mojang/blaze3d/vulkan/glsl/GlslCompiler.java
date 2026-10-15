package com.mojang.blaze3d.vulkan.glsl;

import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.util.ShaderCompileException;
import net.minecraft.client.renderer.ShaderDefines;
import org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage;
import org.enyo.lumen.client.render.LumenShaderCompiler;

/** Test shim: compiles with the 26.3 Lumen GLSL compiler, the path every Lumen pipeline now uses. */
public final class GlslCompiler implements AutoCloseable {
    public IntermediaryShaderModule createIntermediary(String name,String source,ShaderType type)throws ShaderCompileException{
        return new IntermediaryShaderModule(LumenShaderCompiler.compile(name,source,type==ShaderType.VERTEX?Stage.VERTEX:Stage.FRAGMENT,ShaderDefines.EMPTY,java.util.Map.of()));
    }
    @Override public void close(){}
}
