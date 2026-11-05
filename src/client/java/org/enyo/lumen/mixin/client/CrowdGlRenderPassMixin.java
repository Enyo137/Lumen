package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import it.unimi.dsi.fastutil.objects.ReferenceList;
import java.util.Objects;
import org.enyo.lumen.client.crowd.CrowdOptions;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Within one render pass, re-setting the pipeline, index buffer or a uniform to exactly what is
 * already bound marks state dirty and re-issues identical GL binds before the next draw. With one
 * draw per player skin that is ~10 redundant GL calls per player. Identical re-sets are dropped;
 * any actual change still marks state dirty exactly as before.
 */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlRenderPass")
public abstract class CrowdGlRenderPassMixin {
    @org.spongepowered.asm.mixin.Unique private @Nullable BackendRenderPipeline lumenCrowd$pipeline;
    @Shadow @Nullable protected GpuBuffer indexBuffer;
    @Shadow protected IndexType indexType;
    @Shadow @Final protected ReferenceList<Object> uniforms;

    @Inject(method = "setPipeline", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$samePipeline(BackendRenderPipeline pipeline, CallbackInfo ci) {
        if (CrowdOptions.GL_DEDUP && lumenCrowd$pipeline == pipeline) {
            ci.cancel();
            return;
        }
        lumenCrowd$pipeline = pipeline;
    }

    @Inject(method = "setIndexBuffer", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$sameIndexBuffer(@Nullable GpuBuffer indexBuffer, IndexType indexType, CallbackInfo ci) {
        if (CrowdOptions.GL_DEDUP && indexBuffer != null && this.indexBuffer == indexBuffer) {
            this.indexType = indexType; // used per draw, not part of the binding
            ci.cancel();
        }
    }

    @Inject(method = "setUniform", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$sameUniform(int index, @Nullable Object value, CallbackInfo ci) {
        if (CrowdOptions.GL_DEDUP && value != null && index < uniforms.size() && Objects.equals(uniforms.get(index), value)) ci.cancel();
    }
}
