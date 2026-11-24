package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.LevelRenderer;
import org.enyo.lumen.client.render.ShadowRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Shadow casters are drawn before the main frame graph runs. With Improved Transparency on, the
 * level's split targets (item entities, translucent, particles, weather, clouds) are frame-graph
 * handles that only resolve inside their pass, so looking one up throws "Resource is not currently
 * available". Shadow draws are redirected into the shadow pass anyway; answering null makes
 * {@code OutputTarget} fall back to the main target, as it does with the setting off.
 */
@Mixin(LevelRenderer.class)
public abstract class ShadowLevelTargetsMixin {
    @Inject(method = {"itemEntityTarget", "translucentTarget", "particlesTarget", "weatherTarget", "cloudsTarget"},
            at = @At("HEAD"), cancellable = true)
    private void lumen$noFrameGraphTargetsWhileShadowing(CallbackInfoReturnable<RenderTarget> cir) {
        if (ShadowRenderer.drawing != null) cir.setReturnValue(null);
    }
}
