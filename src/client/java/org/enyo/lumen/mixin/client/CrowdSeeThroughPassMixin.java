package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import org.enyo.lumen.client.crowd.NameTagOcclusion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player bodies hide see-through name tags behind them: the pipeline swap of {@link NameTagOcclusion}. */
@Mixin(RenderPass.class)
public abstract class CrowdSeeThroughPassMixin {
    @ModifyVariable(method = "setPipeline", at = @At("HEAD"), argsOnly = true)
    private RenderPipeline lumenCrowd$occludingTags(RenderPipeline pipeline) {
        return NameTagOcclusion.pipeline((RenderPass) (Object) this, pipeline);
    }

    @Inject(method = "setPipeline", at = @At("RETURN"))
    private void lumenCrowd$bindDepths(RenderPipeline pipeline, CallbackInfo ci) {
        NameTagOcclusion.bound((RenderPass) (Object) this, pipeline);
    }
}
