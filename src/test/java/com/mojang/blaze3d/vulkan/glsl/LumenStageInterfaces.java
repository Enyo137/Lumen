package com.mojang.blaze3d.vulkan.glsl;

import com.mojang.renderpearl.util.ShaderCompileException;
import java.util.List;
import org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage;

/** Test shim delegating to the Lumen stage linker, which now works on raw SPIR-V. */
public final class LumenStageInterfaces {
    private LumenStageInterfaces(){}
    public static void link(List<IntermediaryShaderModule> chain,List<Stage> extras)throws ShaderCompileException{
        org.enyo.lumen.client.render.LumenStageInterfaces.link(chain.stream().map(IntermediaryShaderModule::spirv).toList(),extras);
    }
}
