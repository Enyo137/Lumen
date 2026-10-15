package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Keep automated clients invisible: SDL windows are created visible unless flagged hidden. */
@Mixin(Window.class)
public abstract class BackgroundTestWindowMixin {
    private static final long SDL_WINDOW_HIDDEN=0x8L;
    @ModifyArg(method="createWindow",at=@At(value="INVOKE",target="Lcom/mojang/renderpearl/api/device/GpuBackend;createWindow(Ljava/lang/String;IIJ)J"),index=3)
    private long lumen$hiddenTestWindow(long flags){
        return Boolean.getBoolean("lumen.backgroundTest")?flags|SDL_WINDOW_HIDDEN:flags;
    }
}
