package org.enyo.lumen.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Bad Apple's six-level blur pyramid can round small framebuffer dimensions to zero. */
@Pseudo
@Mixin(targets = "meteordevelopment.meteorclient.systems.modules.render.Blur", remap = false)
public abstract class BadAppleBlurMixin {
    @ModifyArgs(method = "createFbo", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createTexture(Ljava/lang/String;ILcom/mojang/renderpearl/api/GpuFormat;IIII)Lcom/mojang/renderpearl/api/textures/GpuTexture;"), remap = false)
    private void lumen$validBlurDimensions(Args args) {
        args.set(3, Math.max(1, (int) args.get(3)));
        args.set(4, Math.max(1, (int) args.get(4)));
    }
}
