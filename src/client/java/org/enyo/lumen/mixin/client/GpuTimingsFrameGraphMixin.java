package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import org.enyo.lumen.client.dev.GpuPassTimings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Each frame-graph pass (main, translucent, weather, clouds...) is a {@link GpuPassTimings} section. */
@Mixin(FrameGraphBuilder.class)
public abstract class GpuTimingsFrameGraphMixin {
    @ModifyVariable(method = "execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V",
            at = @At("HEAD"), argsOnly = true)
    private FrameGraphBuilder.Inspector lumenGpu$passes(FrameGraphBuilder.Inspector inspector) {
        if (!GpuPassTimings.ENABLED) return inspector;
        return new FrameGraphBuilder.Inspector() {
            @Override public void acquireResource(String name) { inspector.acquireResource(name); }
            @Override public void releaseResource(String name) { inspector.releaseResource(name); }
            @Override public void beforeExecutePass(String name) { inspector.beforeExecutePass(name); GpuPassTimings.push(name); }
            @Override public void afterExecutePass(String name) { GpuPassTimings.pop(); inspector.afterExecutePass(name); }
        };
    }
}
