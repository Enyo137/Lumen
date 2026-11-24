package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.VegetationCulling;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Covers Sodium's native path, including shaders disabled, on both graphics backends. */
@Mixin(targets="net.minecraft.client.renderer.ShaderManager$CompilationCache")
public abstract class VegetationShaderSourceMixin {
    @ModifyReturnValue(method="getShaderSource",at=@At("RETURN"))
    private String lumen$plants(String source,Identifier id,ShaderType stage) {
        // Do not cancel getShaderSource's return: that skips other return modifiers (e.g.
        // Sodium Extra's fog varyings) on vertices while fragments still receive them.
        return stage==ShaderType.VERTEX && id.getNamespace().equals("sodium")
                ?VegetationCulling.nativeVertex(source):source;
    }
}
