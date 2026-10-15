package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.rendertype.*;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.GeometryStage;
import org.enyo.lumen.client.render.RenderTypeStageAccess;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RenderType.class)
public abstract class RenderTypeStageMixin implements RenderTypeStageAccess {
    @Shadow @Final private RenderSetup state;
    @Unique private GeometryStage lumen$stage;
    @Unique private int lumen$materialId=-1;
    public RenderSetup lumen$state() { return state; }
    public GeometryStage lumen$stage() { return lumen$stage; }
    public void lumen$stage(GeometryStage stage) { lumen$stage = stage; }
    public int lumen$materialId(){return lumen$materialId;}
    public void lumen$materialId(int id){lumen$materialId=id;}
    @Inject(method = "prepare", at = @At("RETURN"), cancellable = true)
    private void lumen$prepare(CallbackInfoReturnable<PreparedRenderType> cir) {
        if(org.enyo.lumen.client.render.GeometryHooks.guiRendering())return;
        var result = cir.getReturnValue();
        var shadow=org.enyo.lumen.client.render.ShadowRenderer.drawing;
        if(shadow!=null&&lumen$stage!=null) {
            var pipeline=shadow.geometryPipeline(result.pipeline(),lumen$stage,lumen$materialId);
            if(pipeline!=result.pipeline())cir.setReturnValue(lumen$prepared(pipeline,result));
            return;
        }
        var manager = LumenShaderManager.INSTANCE;
        if(shadow!=null)return;
        GeometryStage stage=lumen$stage;
        if(stage==null&&manager!=null&&manager.activeRenderer()!=null){
            stage=switch(org.enyo.lumen.client.render.PipelineShaders.vertexPath(result.pipeline())){
                case "core/glint"->GeometryStage.GLINT;
                case "core/rendertype_crumbling"->GeometryStage.DAMAGED_BLOCK;
                case "core/rendertype_beacon_beam"->GeometryStage.BEACON;
                case "core/rendertype_lightning"->GeometryStage.LIGHTNING;
                default->result.pipeline().getLocation().getPath().contains("eyes")?GeometryStage.EYES:null;
            };
            if(stage!=null&&!manager.activeRenderer().geometryEnabled(stage))stage=null;
        }
        // Draws outside Lumen's world passes fall back to the native pipeline at bind time.
        if (stage == null || manager == null) return;
        var pipeline = manager.geometryPipeline(result.pipeline(), stage,lumen$materialId);
        if (pipeline != result.pipeline()) cir.setReturnValue(lumen$prepared(pipeline,result));
    }
    @Unique private PreparedRenderType lumen$prepared(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,PreparedRenderType result){
        var prepared=new PreparedRenderType(result.name(),pipeline,result.oitPipelineSet(),result.dynamicTransforms(),result.scissorState(),result.textures());
        ((org.enyo.lumen.client.render.PreparedMaterialAccess)(Object)prepared).lumen$material(lumen$materialId);return prepared;
    }
}
