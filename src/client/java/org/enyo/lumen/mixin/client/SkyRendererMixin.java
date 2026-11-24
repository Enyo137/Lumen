package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.world.level.MoonPhase;
import org.enyo.lumen.client.LumenShaderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Honors Iris shaders.properties sun/moon/stars toggles for active legacy packs. */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin {
    private static boolean lumen$skyFeatureDisabled(String key) {
        var manager = LumenShaderManager.INSTANCE;
        var renderer = manager == null ? null : manager.activeRenderer();
        return renderer != null && renderer.legacyPack() && !renderer.legacySkyFeatureEnabled(key);
    }

    @Inject(method = "renderSun", at = @At("HEAD"), cancellable = true)
    private void lumen$skipSun(float rainBrightness, PoseStack poseStack, CallbackInfo ci) {
        if (lumen$skyFeatureDisabled("sun")) ci.cancel();
    }

    @Inject(method = "renderMoon", at = @At("HEAD"), cancellable = true)
    private void lumen$skipMoon(MoonPhase phase, float rainBrightness, PoseStack poseStack, CallbackInfo ci) {
        if (lumen$skyFeatureDisabled("moon")) ci.cancel();
    }

    @Inject(method = "renderStars", at = @At("HEAD"), cancellable = true)
    private void lumen$skipStars(float brightness, PoseStack poseStack, CallbackInfo ci) {
        if (lumen$skyFeatureDisabled("stars")) ci.cancel();
    }
}
