package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.diagnostics.StutterDiagnostics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where each game-loop iteration spends its time, for {@link StutterDiagnostics}. Plain injects: no allocation. */
@Mixin(Minecraft.class)
public abstract class StutterTimingMixin {
    @Unique private static final String PACKETS = "Lnet/minecraft/network/PacketProcessor;processQueuedPackets()V";
    @Unique private static final String TASKS = "Lnet/minecraft/client/Minecraft;runAllTasks()V";
    @Unique private static final String PREPARE = "Lnet/minecraft/client/gui/Gui;update()V";
    @Unique private static final String RENDER = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V";
    @Unique private static final String ACQUIRE = "Lcom/mojang/blaze3d/systems/GpuSurface;acquireNextTexture()V";
    @Unique private static final String SUBMIT = "Lcom/mojang/blaze3d/systems/CommandEncoder;submit()V";
    @Unique private static final String PRESENT = "Lcom/mojang/blaze3d/systems/GpuSurface;present()V";
    @Unique private static final String LIMITER = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V";

    @Inject(method = "runTick", at = @At("HEAD"))
    private void lumenStutter$loop(boolean advance, CallbackInfo ci) { StutterDiagnostics.loopStart(); }
    @Inject(method = "runTick", at = @At("RETURN"))
    private void lumenStutter$loopEnd(boolean advance, CallbackInfo ci) { StutterDiagnostics.loopEnd((Minecraft) (Object) this); }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = PACKETS))
    private void lumenStutter$packets(boolean advance, CallbackInfo ci) { StutterDiagnostics.begin(StutterDiagnostics.PACKETS); }
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = PACKETS, shift = At.Shift.AFTER))
    private void lumenStutter$packetsEnd(boolean advance, CallbackInfo ci) { StutterDiagnostics.end(StutterDiagnostics.PACKETS); }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = TASKS))
    private void lumenStutter$tasks(boolean advance, CallbackInfo ci) { StutterDiagnostics.begin(StutterDiagnostics.TASKS); }
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = TASKS, shift = At.Shift.AFTER))
    private void lumenStutter$tasksEnd(boolean advance, CallbackInfo ci) { StutterDiagnostics.end(StutterDiagnostics.TASKS); }

    @Inject(method = "tick", at = @At("HEAD"))
    private void lumenStutter$tick(CallbackInfo ci) { StutterDiagnostics.begin(StutterDiagnostics.TICKS); }
    @Inject(method = "tick", at = @At("RETURN"))
    private void lumenStutter$tickEnd(CallbackInfo ci) { StutterDiagnostics.end(StutterDiagnostics.TICKS); }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = ACQUIRE))
    private void lumenStutter$acquire(boolean advance, CallbackInfo ci) { StutterDiagnostics.begin(StutterDiagnostics.ACQUIRE); }
    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = ACQUIRE, shift = At.Shift.AFTER))
    private void lumenStutter$acquired(boolean advance, CallbackInfo ci) { StutterDiagnostics.end(StutterDiagnostics.ACQUIRE); }

    // Frame setup: GUI and level updates, picking, extracting the render state, pending GPU tasks.
    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = PREPARE))
    private void lumenStutter$prepare(boolean advance, CallbackInfo ci) { StutterDiagnostics.begin(StutterDiagnostics.PREPARE); }
    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = RENDER))
    private void lumenStutter$render(boolean advance, CallbackInfo ci) {
        StutterDiagnostics.end(StutterDiagnostics.PREPARE);
        StutterDiagnostics.begin(StutterDiagnostics.RECORD);
    }
    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = RENDER, shift = At.Shift.AFTER))
    private void lumenStutter$rendered(boolean advance, CallbackInfo ci) { StutterDiagnostics.end(StutterDiagnostics.RECORD); }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = SUBMIT))
    private void lumenStutter$submit(boolean advance, CallbackInfo ci) { StutterDiagnostics.begin(StutterDiagnostics.SUBMIT); }
    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = SUBMIT, shift = At.Shift.AFTER))
    private void lumenStutter$submitted(boolean advance, CallbackInfo ci) { StutterDiagnostics.end(StutterDiagnostics.SUBMIT); }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = PRESENT))
    private void lumenStutter$present(boolean advance, CallbackInfo ci) { StutterDiagnostics.begin(StutterDiagnostics.PRESENT); }
    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = PRESENT, shift = At.Shift.AFTER))
    private void lumenStutter$presented(boolean advance, CallbackInfo ci) { StutterDiagnostics.end(StutterDiagnostics.PRESENT); }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = LIMITER))
    private void lumenStutter$limit(boolean advance, CallbackInfo ci) { StutterDiagnostics.begin(StutterDiagnostics.LIMITER); }
    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = LIMITER, shift = At.Shift.AFTER))
    private void lumenStutter$limited(boolean advance, CallbackInfo ci) { StutterDiagnostics.end(StutterDiagnostics.LIMITER); }
}
