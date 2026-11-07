package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.dev.CrowdFrameTimer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class CrowdFrameTimerMixin {
    @Inject(method = "renderFrame", at = @At("HEAD"))
    private void lumenCrowdTest$start(boolean advanceGameTime, CallbackInfo ci) { CrowdFrameTimer.start(); }

    @Inject(method = "renderFrame", at = @At("RETURN"))
    private void lumenCrowdTest$end(boolean advanceGameTime, CallbackInfo ci) { CrowdFrameTimer.end(); }

    @Inject(method = "runTick", at = @At("HEAD"))
    private void lumenCrowdTest$loopStart(boolean advanceGameTime, CallbackInfo ci) { CrowdFrameTimer.loopStart(); }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void lumenCrowdTest$loopEnd(boolean advanceGameTime, CallbackInfo ci) { CrowdFrameTimer.loopEnd(); }
}
