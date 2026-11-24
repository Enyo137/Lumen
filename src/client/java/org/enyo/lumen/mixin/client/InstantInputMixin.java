package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.enyo.lumen.client.InstantInput;
import org.enyo.lumen.client.diagnostics.StutterDiagnostics;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Handles key and mouse presses in the frame they arrive instead of the next client tick (see
 * {@link InstantInput}). Runs right after the mouse has turned the player, so the crosshair target is
 * the one this frame draws.
 */
@Mixin(Minecraft.class)
public abstract class InstantInputMixin {
    @Shadow public ClientLevel level;
    @Shadow public LocalPlayer player;
    @Shadow public MultiPlayerGameMode gameMode;
    @Shadow @Final public Gui gui;
    @Shadow private volatile boolean pause;
    @Shadow @Final private DeltaTracker.Timer deltaTracker;

    @Shadow private void pick(float partialTicks) { throw new AssertionError(); }
    @Shadow private void handleKeybinds() { throw new AssertionError(); }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;handleAccumulatedMovement()V", shift = At.Shift.AFTER))
    private void lumen$instantInput(boolean advanceGameTime, CallbackInfo ci) {
        if (!InstantInput.enabled || !InstantInput.pending) return;
        InstantInput.pending = false;
        if (!advanceGameTime || pause || level == null || player == null || gameMode == null
                || gui.screen() != null || gui.overlay() != null) return;
        StutterDiagnostics.begin(StutterDiagnostics.INSTANT_INPUT);
        pick(deltaTracker.getGameTimeDeltaPartialTick(false));
        InstantInput.inFramePass = true;
        try {
            handleKeybinds();
        } finally {
            InstantInput.inFramePass = false;
        }
        StutterDiagnostics.end(StutterDiagnostics.INSTANT_INPUT);
    }

    /** The tick consumed every press itself. */
    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void lumen$tickHandled(CallbackInfo ci) {
        if (!InstantInput.inFramePass) InstantInput.pending = false;
    }

    /** Mining progress advances once per tick: never from the frame pass. */
    @WrapWithCondition(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;continueAttack(Z)V"))
    private boolean lumen$continueAttackOnTick(Minecraft self, boolean down) {
        return !InstantInput.inFramePass;
    }

    /** Holding use repeats on the tick's right-click delay; only the press itself moves to the frame. */
    @WrapWithCondition(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;startUseItem()V", ordinal = 1))
    private boolean lumen$heldUseOnTick(Minecraft self) {
        return !InstantInput.inFramePass;
    }
}
