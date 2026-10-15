package org.enyo.lumen.mixin.client;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import org.enyo.lumen.client.ShaderLoadingActivity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Echo only server-issued liveness challenges; world packets retain native ordering. */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ShaderLoadingNetworkMixin {
    @Shadow @Final protected Connection connection;
    @Inject(method="handleKeepAlive", at=@At("HEAD"), cancellable=true)
    private void lumen$keepAlive(ClientboundKeepAlivePacket packet, CallbackInfo ci) {
        if (ShaderLoadingActivity.active()) {
            connection.send(new ServerboundKeepAlivePacket(packet.getId())); ci.cancel();
        }
    }
    @Inject(method="handlePing", at=@At("HEAD"), cancellable=true)
    private void lumen$ping(ClientboundPingPacket packet, CallbackInfo ci) {
        if (ShaderLoadingActivity.active()) {
            connection.send(new ServerboundPongPacket(packet.getId())); ci.cancel();
        }
    }
}
