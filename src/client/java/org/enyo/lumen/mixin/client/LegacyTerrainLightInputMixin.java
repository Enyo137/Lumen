package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.SpvModule;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import net.minecraft.client.renderer.ShaderDefines;
import org.enyo.lumen.client.render.TerrainLightMask;
import org.spongepowered.asm.mixin.Mixin;

/** Keep stamped terrain lighting identical in native packs and with shaders Off. OpenGL is untouched. */
@Mixin(GlslCompiler.class)
public abstract class LegacyTerrainLightInputMixin {
    @WrapMethod(method="compileToSpv")
    private SpvModule lumen$lightBytes(String name,String source,ShaderType type,ShaderDefines defines,ShaderSource shaderSource,Operation<SpvModule> original){
        return original.call(name,type==ShaderType.VERTEX?TerrainLightMask.apply(source):source,type,defines,shaderSource);
    }
}
