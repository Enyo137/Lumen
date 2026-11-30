package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.LevelRenderer;
import org.enyo.lumen.client.render.ShadowRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelRenderer.class)
public abstract class ShadowLevelTargetsMixin {
    @Inject(method = {"itemEntityTarget", "translucentTarget", "particlesTarget", "weatherTarget", "cloudsTarget"},
            at = @At("HEAD"), cancellable = true)
    private void lumen$noFrameGraphTargetsWhileShadowing(CallbackInfoReturnable<RenderTarget> cir) {
        if (ShadowRenderer.drawing != null) cir.setReturnValue(null);
    }
}
