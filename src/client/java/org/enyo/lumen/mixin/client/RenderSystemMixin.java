package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import org.enyo.lumen.client.LumenClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reports the actual backend once the game has created its GPU device. */
@Mixin(RenderSystem.class)
public abstract class RenderSystemMixin {
    @Inject(method = "initRenderer", at = @At("RETURN"))
    private static void lumen$reportBackend(GpuDevice device, CallbackInfo ci) {
        var info = device.getDeviceInfo();
        LumenClient.LOGGER.info("Lumen renderer: backend={}, GPU={}, vendor={}, driver={}",
                info.backendName(), info.name(), info.vendorName(), info.driverInfo());
    }
}
