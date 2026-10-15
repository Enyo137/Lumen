package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.enyo.lumen.client.LumenShaderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.3 draws prepared render types into a pass supplied by the caller. Lumen skips draws the shadow pass
 * cannot cast and attaches each draw's material ID after the pipeline is bound.
 */
@Mixin(PreparedRenderType.class)
public abstract class GeometryRenderPassMixin implements org.enyo.lumen.client.render.PreparedMaterialAccess {
    @Unique private int lumen$material=-1;
    public int lumen$material(){return lumen$material;}
    public void lumen$material(int id){lumen$material=id;}
    @Shadow public abstract RenderPipeline pipeline();
    @Shadow private void draw(net.minecraft.client.renderer.StagedVertexBuffer.ExecuteInfo info,RenderPass pass,RenderPipeline pipeline){throw new AssertionError();}
    @Unique private static boolean lumen$glintReplay;
    /** 26.3 folds glint into item and entity pipelines; packs keep their glint stage through a second draw. */
    @Inject(method="draw",at=@At("RETURN"))
    private void lumen$fusedGlint(net.minecraft.client.renderer.StagedVertexBuffer.ExecuteInfo info,RenderPass pass,RenderPipeline pipeline,CallbackInfo ci){
        if(lumen$glintReplay||!(pass instanceof org.enyo.lumen.client.render.WorldRenderPass))return;
        var manager=LumenShaderManager.INSTANCE;var renderer=manager==null?null:manager.activeRenderer();
        if(renderer==null)return;
        var glint=renderer.fusedGlintPipeline(org.enyo.lumen.client.render.GeometryHooks.nativePipeline(pipeline));
        if(glint==null)return;
        lumen$glintReplay=true;
        try{draw(info,pass,glint);}finally{lumen$glintReplay=false;}
    }
    @Inject(method="draw",at=@At("HEAD"),cancellable=true)
    private void lumen$skipUnsupportedShadow(CallbackInfo ci){
        var shadow=org.enyo.lumen.client.render.ShadowRenderer.drawing;
        if(shadow!=null&&!shadow.owns(pipeline()))ci.cancel();
    }
    @Inject(method="draw",at=@At(value="INVOKE",target="Lcom/mojang/renderpearl/api/commands/RenderPass;setPipeline(Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;)V",shift=At.Shift.AFTER))
    private void lumen$material(net.minecraft.client.renderer.StagedVertexBuffer.ExecuteInfo info,RenderPass pass,RenderPipeline pipeline,CallbackInfo ci){
        if(org.enyo.lumen.client.render.GeometryHooks.guiRendering())return;
        var shadow=org.enyo.lumen.client.render.ShadowRenderer.drawing;
        if(shadow!=null){shadow.bindDrawMaterial(pass,lumen$material);return;}
        var manager=LumenShaderManager.INSTANCE;var renderer=manager==null?null:manager.activeRenderer();
        if(renderer!=null)renderer.bindDrawMaterial(pass,lumen$material);
    }
}
