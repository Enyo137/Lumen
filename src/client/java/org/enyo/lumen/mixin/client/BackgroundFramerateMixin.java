package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Yield CPU/GPU time as soon as another application has focus. */
@Mixin(FramerateLimitTracker.class)
public abstract class BackgroundFramerateMixin {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void lumen$limitBackgroundFrames(CallbackInfoReturnable<Integer> cir) {
        if (!minecraft.getWindow().isFocused()) {
            // Keep stricter user, minimized-window and AFK limits intact. Never
            // change the saved option, so foreground performance returns immediately.
            cir.setReturnValue(Math.min(cir.getReturnValueI(), 60));
        }
    }
}
