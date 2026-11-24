package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.glsl.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GlslCompiler.class)
public abstract class NativeOutputLocationsMixin {
    @Inject(method = "createIntermediary", at = @At("RETURN"))
    private void lumen$outputs(String name, String source, ShaderType type, CallbackInfoReturnable<IntermediaryShaderModule> ci) {
        if (source.contains("#define LUMEN_STORAGE 1")) {
            LumenStorageReflection.separate(ci.getReturnValue());
        }
        if (type == ShaderType.FRAGMENT && source.contains("#define LUMEN_NATIVE 1")) {
            try { LumenOutputLocations.restore(ci.getReturnValue(),source); }
            catch (RuntimeException e) { ci.getReturnValue().close(); throw e; }
        }
    }
}
