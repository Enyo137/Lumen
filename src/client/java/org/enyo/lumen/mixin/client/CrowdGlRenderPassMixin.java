package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.HashMap;
import org.enyo.lumen.client.crowd.CrowdOptions;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Within one render pass, re-setting the pipeline, a uniform or a texture to exactly what is
 * already bound marks state dirty and re-issues identical GL binds before the next draw. With one
 * draw per player skin that is ~10 redundant GL calls per player. Identical re-sets are dropped;
 * any actual change still marks state dirty exactly as before.
 */
@Mixin(targets = "com.mojang.blaze3d.opengl.GlRenderPass")
public abstract class CrowdGlRenderPassMixin {
    @Unique private @Nullable RenderPipeline lumenCrowd$pipeline;
    @Shadow @Final protected HashMap<String, GpuBufferSlice> uniforms;
    @Shadow @Final protected HashMap<String, ?> samplers;

    @Inject(method = "setPipeline", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$samePipeline(RenderPipeline pipeline, CallbackInfo ci) {
        if (CrowdOptions.GL_DEDUP && lumenCrowd$pipeline == pipeline) {
            ci.cancel();
            return;
        }
        lumenCrowd$pipeline = pipeline;
    }

    @Inject(method = "setUniform(Ljava/lang/String;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$sameSlice(String name, @Nullable GpuBufferSlice value, CallbackInfo ci) {
        if (CrowdOptions.GL_DEDUP && value != null && value.equals(uniforms.get(name))) ci.cancel();
    }

    @Inject(method = "setUniform(Ljava/lang/String;Lcom/mojang/blaze3d/buffers/GpuBuffer;)V", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$sameBuffer(String name, @Nullable GpuBuffer value, CallbackInfo ci) {
        if (!CrowdOptions.GL_DEDUP || value == null) return;
        GpuBufferSlice bound = uniforms.get(name);
        if (bound != null && bound.buffer() == value && bound.offset() == 0 && bound.length() == value.size()) ci.cancel();
    }

    /** What this pass last bound under each sampler name; only bindTexture changes those bindings. */
    @Unique private final HashMap<String, Object[]> lumenCrowd$textures = new HashMap<>();

    @Inject(method = "bindTexture", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$sameTexture(String name, @Nullable GpuTextureView view, @Nullable GpuSampler sampler, CallbackInfo ci) {
        Object[] bound = lumenCrowd$textures.get(name);
        if (CrowdOptions.GL_DEDUP && view != null && bound != null && bound[0] == view && bound[1] == sampler && samplers.containsKey(name)) {
            ci.cancel();
            return;
        }
        if (view == null) lumenCrowd$textures.remove(name);
        else lumenCrowd$textures.put(name, new Object[] {view, sampler});
    }
}
