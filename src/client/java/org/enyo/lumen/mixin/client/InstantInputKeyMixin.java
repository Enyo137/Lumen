package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.enyo.lumen.client.InstantInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks that a press (or a release, e.g. letting go of a drawn bow) is waiting for {@link InstantInput}. */
@Mixin(KeyMapping.class)
public abstract class InstantInputKeyMixin {
    @Inject(method = "click", at = @At("HEAD"))
    private static void lumen$pressed(InputConstants.Key key, CallbackInfo ci) {
        InstantInput.pending = true;
    }

    @Inject(method = "set", at = @At("HEAD"))
    private static void lumen$released(InputConstants.Key key, boolean state, CallbackInfo ci) {
        if (!state) InstantInput.pending = true;
    }
}
