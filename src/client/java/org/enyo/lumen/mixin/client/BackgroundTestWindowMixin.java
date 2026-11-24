package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep automated clients invisible from their first window presentation. */
@Mixin(Minecraft.class)
public abstract class BackgroundTestWindowMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwShowWindow(J)V"))
    private void lumen$showTestWindow(long window) {
        if (!Boolean.getBoolean("lumen.backgroundTest")) GLFW.glfwShowWindow(window);
    }
}
