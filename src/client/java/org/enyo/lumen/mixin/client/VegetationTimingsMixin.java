package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.GameRenderer;
import org.enyo.lumen.client.dev.VegetationFrameTimings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class VegetationTimingsMixin {
    @Inject(method="render",at=@At("HEAD")) private void lumen$begin(CallbackInfo ci){VegetationFrameTimings.begin();}
    @Inject(method="render",at=@At("RETURN")) private void lumen$end(CallbackInfo ci){VegetationFrameTimings.end();}
}
