package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.VegetationCulling;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets="net.minecraft.client.renderer.ShaderManager$CompilationCache")
public abstract class VegetationShaderSourceMixin {
    @ModifyReturnValue(method="getShaderSource",at=@At("RETURN"))
    private String lumen$plants(String source,Identifier id,ShaderType stage) {

        return stage==ShaderType.VERTEX && id.getNamespace().equals("sodium")
                ?VegetationCulling.nativeVertex(source):source;
    }
}
