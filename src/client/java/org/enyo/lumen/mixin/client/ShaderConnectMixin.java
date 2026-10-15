package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.enyo.lumen.client.gui.ShaderLoadingScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ConnectScreen.class)
public abstract class ShaderConnectMixin {
    @Inject(method = "startConnecting", at = @At("HEAD"), cancellable = true)
    private static void lumen$prepareBeforeConnecting(Screen parent, Minecraft client, ServerAddress address,
            ServerData data, boolean quickPlay, TransferState transfer, CallbackInfo ci) {
        if (ShaderLoadingScreen.beforeJoin(client, () -> ConnectScreen.startConnecting(parent, client, address, data, quickPlay, transfer))) ci.cancel();
    }
}
