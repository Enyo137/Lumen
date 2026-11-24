package org.enyo.lumen.mixin.client;

import net.minecraft.client.gui.render.GuiRenderer;
import org.enyo.lumen.client.dev.GpuPassTimings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiRenderer.class)
public abstract class GpuTimingsGuiMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void lumenGpu$gui(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.push("gui"); }

    @Inject(method = "render", at = @At("RETURN"))
    private void lumenGpu$guiEnd(CallbackInfo ci) { if (GpuPassTimings.ENABLED) GpuPassTimings.pop(); }
}
