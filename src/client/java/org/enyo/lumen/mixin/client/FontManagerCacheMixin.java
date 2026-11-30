package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.enyo.lumen.client.render.PreparedTextCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FontManager.class)
public abstract class FontManagerCacheMixin {
    @Inject(method = "apply", at = @At("HEAD"))
    private void lumen$invalidateOnApply(@Coerce Object preparation, ProfilerFiller profiler, CallbackInfo ci) {
        lumen$invalidate();
    }

    @Inject(method = "updateOptions", at = @At("HEAD"))
    private void lumen$invalidateOnOptions(Options options, CallbackInfo ci) {
        lumen$invalidate();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void lumen$invalidateOnClose(CallbackInfo ci) {
        lumen$invalidate();
    }

    @Unique
    private static void lumen$invalidate() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            PreparedTextCache.invalidateAll(minecraft);
        } else {
            PreparedTextCache.invalidateAll();
        }
    }
}
