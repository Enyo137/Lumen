package org.enyo.lumen.mixin.client;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.enyo.lumen.client.diagnostics.StutterDiagnostics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts chunks applied on the render thread, so a packet-handling stutter can say how many arrived. */
@Mixin(ClientPacketListener.class)
public abstract class StutterChunkMixin {
    @Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"))
    private void lumenStutter$chunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) { StutterDiagnostics.chunkReceived(); }
}
