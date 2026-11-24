package org.enyo.lumen.client.render;

import java.util.*;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.rendertype.RenderType;


/** Submission provenance is retained until deferred geometry preparation finishes. */
public final class GeometryHooks {
    public record Scope(GeometryStage stage,int materialId){}
    private static Scope current;
    private static boolean guiRendering;
    public static void beginGui(){finishFrame();guiRendering=true;}
    public static void endGui(){finishFrame();guiRendering=false;}
    public static boolean guiRendering(){return guiRendering;}
    private static final Map<SubmitNode, Scope> submissions = new IdentityHashMap<>();
    private static final Map<RenderType, Map<Scope, RenderType>> types = new WeakHashMap<>();
    private static RenderType lastSource, lastTagged;
    private static Scope lastScope;
    private static final Map<com.mojang.blaze3d.pipeline.RenderPipeline, com.mojang.blaze3d.pipeline.RenderPipeline> nativePipelines = new WeakHashMap<>();
    private GeometryHooks() { }
    public static GeometryStage current() { return current==null?null:current.stage(); }
    public static Scope push(GeometryStage stage) {return push(stage,-1);}
    public static Scope push(GeometryStage stage,int materialId){return push(stage==null?null:new Scope(stage,materialId));}
    public static Scope push(Scope scope) {
        Scope previous = current;
        // A special block-entity model rendered as a first-person item is still a hand.
        current = previous!=null&&previous.stage()==GeometryStage.HAND&&scope!=null&&scope.stage()!=GeometryStage.HAND ? previous : scope;
        return previous;
    }
    public static void restore(Scope scope) { current = scope; }
    public static void submitted(SubmitNode submit) {
        if (active(current())) submissions.put(submit, current);
    }
    public static boolean active(GeometryStage stage) {
        if(guiRendering||stage==null)return false;
        var manager = org.enyo.lumen.client.LumenShaderManager.INSTANCE;
        var renderer = manager == null ? null : manager.activeRenderer();
        return ShadowRenderer.drawing!=null || renderer != null && renderer.geometryEnabled(stage);
    }
    public static LegacyMaterialMap materials(){
        if(ShadowRenderer.drawing!=null)return ShadowRenderer.drawing.materialIds();
        var manager=org.enyo.lumen.client.LumenShaderManager.INSTANCE;var renderer=manager==null?null:manager.activeRenderer();
        return renderer==null?null:renderer.legacyMaterialIds();
    }
    public static Scope scope(SubmitNode submit){return submissions.get(submit);}
    public static GeometryStage stage(SubmitNode submit) {var scope=submissions.get(submit);return scope==null?null:scope.stage();}
    public static boolean hasSubmissions() { return !submissions.isEmpty(); }
    public static void finishFrame() {
        submissions.clear(); current = null;
        lastSource = null; lastTagged = null; lastScope = null;
    }
    static void remember(com.mojang.blaze3d.pipeline.RenderPipeline pipeline, com.mojang.blaze3d.pipeline.RenderPipeline original) { nativePipelines.put(pipeline, original); }
    public static com.mojang.blaze3d.pipeline.RenderPipeline nativePipeline(com.mojang.blaze3d.pipeline.RenderPipeline pipeline) { return nativePipelines.getOrDefault(pipeline, pipeline); }
    public static RenderType tagged(RenderType original) {
        if (!active(current()) || original.isOutline() || !VulkanPackRenderer.isVulkan()) return original;
        if (FeatureBatching.ENABLED && original == lastSource && current == lastScope) return lastTagged;
        var stages = types.computeIfAbsent(original, ignored -> new HashMap<>());
        var tagged = stages.computeIfAbsent(current, scope -> {
            var clone = RenderType.create("lumen_" + scope.stage().key+"_"+scope.materialId(), ((RenderTypeStageAccess)original).lumen$state());
            ((RenderTypeStageAccess)clone).lumen$stage(scope.stage());
            ((RenderTypeStageAccess)clone).lumen$materialId(scope.materialId());
            return clone;
        });
        lastSource = original;
        lastScope = current;
        lastTagged = tagged;
        return tagged;
    }
}
