package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.crowd.CrowdBudget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Measures each loop's work for the adaptive crowd LOD ({@link CrowdBudget}): the whole
 * runTick (packets, ticks, frame) minus the frame limiter's sleep and, with vsync on, the wait for the swap.
 */
@Mixin(Minecraft.class)
public class CrowdBudgetMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void lumenCrowd$budgetStart(boolean advanceGameTime, CallbackInfo ci) { CrowdBudget.frameStart(); }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void lumenCrowd$budgetEnd(boolean advanceGameTime, CallbackInfo ci) { CrowdBudget.frameEnd(); }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V"))
    private void lumenCrowd$limiterStart(boolean advanceGameTime, CallbackInfo ci) { CrowdBudget.idleStart(); }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V", shift = At.Shift.AFTER))
    private void lumenCrowd$limiterEnd(boolean advanceGameTime, CallbackInfo ci) { CrowdBudget.idleEnd(); }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V"))
    private void lumenCrowd$presentStart(boolean advanceGameTime, CallbackInfo ci) {
        // With vsync the swap waits for the display, which is idle time; without it, a wait there is the GPU's cost.
        if (((Minecraft) (Object) this).options.enableVsync().get()) CrowdBudget.idleStart();
    }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER))
    private void lumenCrowd$presentEnd(boolean advanceGameTime, CallbackInfo ci) { CrowdBudget.idleEnd(); }
}
