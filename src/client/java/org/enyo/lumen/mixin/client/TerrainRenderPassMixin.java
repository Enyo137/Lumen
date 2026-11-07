package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import org.enyo.lumen.client.render.LogicalPipelineAccess;
import org.enyo.lumen.client.render.NativePipelines;
import org.enyo.lumen.client.render.TerrainPassHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draw code now binds compiled pipelines. Lumen maps the handle back to the pipeline the draw chose,
 * lets terrain/geometry/shadow passes substitute their program, and tells the Vulkan pass which
 * logical Lumen pipeline is bound so it can attach that dimension's storage and mesh descriptors.
 */
@Mixin(FrontendRenderPass.class)
public abstract class TerrainRenderPassMixin {
    @Shadow @Final private RenderPassBackend backend;
    @ModifyVariable(method="setPipeline",at=@At("HEAD"),argsOnly=true)
    private CompiledRenderPipeline lumen$terrainPipeline(CompiledRenderPipeline compiled){
        if(!TerrainPassHooks.interceptsPipelines()&&NativePipelines.logical(compiled)==null){
            // Always clear the backend binding on native draws, including after disabling shaders.
            if(backend instanceof LogicalPipelineAccess access)access.lumen$logical(null);
            return compiled;
        }
        var original=NativePipelines.source(compiled);
        if(original!=null){
            var replacement=TerrainPassHooks.pipeline((RenderPass)(Object)this,original);
            if(replacement!=original)compiled=NativePipelines.resolve(replacement);
        }
        if(backend instanceof LogicalPipelineAccess access)access.lumen$logical(NativePipelines.logical(compiled));
        return compiled;
    }
    @Inject(method="close",at=@At("RETURN"))
    private void lumen$close(CallbackInfo ci){TerrainPassHooks.closed((RenderPass)(Object)this);}
}
