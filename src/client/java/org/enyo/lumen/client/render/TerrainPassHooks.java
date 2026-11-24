package org.enyo.lumen.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import java.util.IdentityHashMap;
import java.util.Map;

/** Only render passes explicitly created by terrain draw hooks are intercepted. */
public final class TerrainPassHooks {
    private static final Map<RenderPass, VulkanPackRenderer> PASSES = new IdentityHashMap<>();
    private static final Map<RenderPass, ShadowRenderer> SHADOWS = new IdentityHashMap<>();
    private static final Map<RenderPass, PbrTextures> MATERIALS = new IdentityHashMap<>();
    private static final Map<RenderPass,VulkanPackRenderer> OWNERS=new IdentityHashMap<>();
    private record Special(VulkanPackRenderer renderer,GeometryStage stage,int renderStage) { }
    private static final Map<RenderPass,Special> SPECIAL=new IdentityHashMap<>();
    static void registerSpecial(RenderPass pass,VulkanPackRenderer renderer,GeometryStage stage,int renderStage){SPECIAL.put(pass,new Special(renderer,stage,renderStage));}
    static void registerMaterials(RenderPass pass,PbrTextures textures) {
        MATERIALS.put(pass,textures);
        // Color-only layouts never bind Sampler0. Their descriptor layout still
        // needs valid companion defaults; textured draws replace these later.
        textures.bind(pass,null);
    }
    public static void bindMaterials(RenderPass pass,com.mojang.blaze3d.textures.GpuTextureView albedo) {
        var materials = MATERIALS.get(pass);
        if(materials != null) materials.bind(pass,albedo);
    }
    private static final java.util.Set<RenderPass> GEOMETRY = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    public static void registerGeometry(RenderPass pass) { GEOMETRY.add(pass); }
    public static void registerGeometry(RenderPass pass,VulkanPackRenderer renderer){GEOMETRY.add(pass);OWNERS.put(pass,renderer);}
    public static void registerShadow(RenderPass pass, ShadowRenderer renderer) { SHADOWS.put(pass, renderer); }
    private static final boolean GEOMETRY_SMOKE_TEST = Boolean.getBoolean("lumen.geometrySmokeTest");
    private TerrainPassHooks() { }
    public static boolean interceptsPipelines() {
        return !PASSES.isEmpty()||!SHADOWS.isEmpty()||!GEOMETRY.isEmpty()||!SPECIAL.isEmpty();
    }
    static void register(RenderPass pass, VulkanPackRenderer renderer) { PASSES.put(pass, renderer); }
    public static RenderPipeline pipeline(RenderPass pass, RenderPipeline original) {
        if(GeometryHooks.guiRendering())return GeometryHooks.nativePipeline(original);
        if (GEOMETRY_SMOKE_TEST && GeometryHooks.nativePipeline(original) != original && !GEOMETRY.contains(pass)) org.enyo.lumen.client.LumenClient.LOGGER.info("Geometry fallback outside registered pass: {}", original);
        var shadow = SHADOWS.get(pass);
        if (shadow != null){var pipeline=shadow.owns(original)?shadow.currentCasterPipeline(original):shadow.pipeline(original);shadow.bindLegacy(pass,pipeline);return pipeline;}
        if (GEOMETRY.contains(pass) && ShadowRenderer.drawing != null){var renderer=ShadowRenderer.drawing;var pipeline=renderer.currentCasterPipeline(original);renderer.bindLegacy(pass,pipeline);return pipeline;}
        var special=SPECIAL.get(pass);if(special!=null){var pipeline=special.renderer.geometryPipeline(original,special.stage,-1,special.renderStage);special.renderer.bindLegacyPipeline(pass,pipeline);return pipeline;}
        var renderer = PASSES.get(pass);
        var pipeline=renderer == null ? (GEOMETRY.contains(pass) ? original : GeometryHooks.nativePipeline(original)) : renderer.terrainPipeline(original);
        var owner=renderer==null?OWNERS.get(pass):renderer;if(owner!=null)owner.bindLegacyPipeline(pass,pipeline);return pipeline;
    }
    public static void closed(RenderPass pass) { var renderer=OWNERS.remove(pass);if(renderer==null)renderer=PASSES.get(pass);if(renderer!=null)renderer.closedPass(pass);PASSES.remove(pass); SHADOWS.remove(pass); GEOMETRY.remove(pass); MATERIALS.remove(pass); SPECIAL.remove(pass); }
    static void forget(VulkanPackRenderer renderer) { PASSES.values().removeIf(value -> value == renderer); }
}
