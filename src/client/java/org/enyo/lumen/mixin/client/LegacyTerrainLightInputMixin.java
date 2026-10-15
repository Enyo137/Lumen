package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule;
import org.spongepowered.asm.mixin.Mixin;

/** Keep stamped terrain lighting identical in native packs and with shaders Off. OpenGL is untouched. */
@Mixin(GlslCompiler.class)
public abstract class LegacyTerrainLightInputMixin {
    @WrapMethod(method="createIntermediary")
    private IntermediaryShaderModule lumen$lightBytes(String name,String source,ShaderType type,Operation<IntermediaryShaderModule> original){
        if(type==ShaderType.VERTEX)source=source.replaceFirst("\\bin\\s+ivec2\\s+UV2\\s*;","$0\n#define UV2 (UV2 & ivec2(255))\n");
        return original.call(name,source,type);
    }
}
