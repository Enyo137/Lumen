package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import org.enyo.lumen.client.render.LumenIncludes;
import org.enyo.lumen.client.render.NativePipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Minecraft 26.3 resolves every draw's pipeline through RenderSystem. Lumen's pipelines are compiled
 * by Lumen, so they are served here instead of being recompiled from vanilla shader sources; Lumen
 * also tracks which compiled handle belongs to which vanilla pipeline for its pass hooks.
 */
@Mixin(RenderSystem.class)
public abstract class RenderSystemPipelineMixin {
    @Inject(method="getCompiledPipelineNullable",at=@At("HEAD"),cancellable=true)
    private static void lumen$owned(RenderPipeline pipeline,CallbackInfoReturnable<CompiledRenderPipeline> cir){
        var compiled=NativePipelines.get(pipeline);
        if(compiled!=null)cir.setReturnValue(compiled);
    }
    @Inject(method="getCompiledPipelineNullable",at=@At("RETURN"))
    private static void lumen$vanilla(RenderPipeline pipeline,CallbackInfoReturnable<CompiledRenderPipeline> cir){
        if(cir.getReturnValue()!=null)NativePipelines.vanilla(cir.getReturnValue(),pipeline);
    }
    /** Resource reloads install a new cache; Lumen refreshes its copy of shader sources and includes. */
    @Inject(method="setCurrentPipelineCache",at=@At("HEAD"))
    private static void lumen$reloaded(PipelineCache cache,CallbackInfoReturnable<PipelineCache> cir){
        LumenIncludes.configs(((PipelineCacheAccessor)cache).lumen$shaderSource());
        LumenIncludes.reload(net.minecraft.client.Minecraft.getInstance().getResourceManager());
        NativePipelines.reloaded();
    }
}
