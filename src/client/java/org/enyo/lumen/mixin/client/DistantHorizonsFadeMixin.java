package org.enyo.lumen.mixin.client;

import org.enyo.lumen.client.compat.DistantHorizonsBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** DH skips its vanilla-terrain fade for Iris packs; it would composite into Minecraft's color under Lumen too. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.ClientApi", remap = false)
public abstract class DistantHorizonsFadeMixin {
    @Inject(method = {"renderFadeOpaque", "renderFadeTransparent"}, at = @At("HEAD"), cancellable = true)
    private void lumen$skipFade(CallbackInfo ci) {
        if (DistantHorizonsBridge.active()) ci.cancel();
    }
}
