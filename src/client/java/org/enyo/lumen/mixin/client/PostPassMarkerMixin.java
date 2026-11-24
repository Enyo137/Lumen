package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.blaze3d.systems.RenderPass;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.PostMarkerSpecialization;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Binds a pack post shader's marker-clear variant while its marker texels are empty (see PostMarkerSpecialization). */
@Mixin(PostPass.class)
public abstract class PostPassMarkerMixin {
    @Shadow @Final private String name;
    @Shadow @Final private List<PostPass.Input> inputs;

    @WrapOperation(method = "lambda$addToFrame$1", at = @At(value = "INVOKE", target =
            "Lcom/mojang/blaze3d/systems/RenderPass;setPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
    private void lumen$markerVariant(RenderPass pass, RenderPipeline pipeline, Operation<Void> original) {
        original.call(pass, PostMarkerSpecialization.choose((PostPass) (Object) this, pipeline, inputs, name));
    }

    @Inject(method = "lambda$addToFrame$1", at = @At("RETURN"))
    private void lumen$markerReadback(ResourceHandle<RenderTarget> output, GpuBufferSlice info,
                                      Map<Identifier, ResourceHandle<RenderTarget>> targets, CallbackInfo ci) {
        PostMarkerSpecialization.afterPass((PostPass) (Object) this, targets);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void lumen$markerRelease(CallbackInfo ci) {
        PostMarkerSpecialization.release((PostPass) (Object) this);
    }
}
