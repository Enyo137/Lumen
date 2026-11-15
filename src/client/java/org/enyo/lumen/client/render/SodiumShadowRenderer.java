package org.enyo.lumen.client.render;

import java.util.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.*;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.enyo.lumen.mixin.client.SodiumShadowAccessor;

/** Builds fresh caster lists from resident regions; scene visibility and face culling are not reused. */
final class SodiumShadowRenderer {
    private boolean[] savedDrawFlags;
    private boolean[] shadowDrawFlags;
    private final ShadowPreparation preparation=new ShadowPreparation();
    private final ArrayList<ChunkRenderList> lists=new ArrayList<>();
    private final Map<net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion,ChunkRenderList> storage=new IdentityHashMap<>();
    private final Set<net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion> resident=Collections.newSetFromMap(new IdentityHashMap<>());
    private final ChunkRenderListIterable iterable=reverse -> (reverse ? lists.reversed() : lists).iterator();
    void render(ShadowRenderer shadow) {
        var world = SodiumWorldRenderer.instance();
        var access = (SodiumShadowAccessor)world;
        var manager = access.lumen$sections();
        if (manager == null) return;
        boolean reuse=shadow.translucent()&&preparation.reusable(manager,ShadowBatchEpoch.revision());
        if(!reuse) {
        preparation.finish();
        lists.clear();resident.clear();
        for (var region : manager.regions.getLoadedRegions()) {
            resident.add(region);
            // Reject whole resident regions before scanning 256 sections or allocating a list.
            // Use Sodium's dimensions, and the same caster volume as the leaf tests: scene
            // occlusion/frustum visibility cannot safely reject off-screen shadow casters.
            int ox=region.getOriginX(),oy=region.getOriginY(),oz=region.getOriginZ();
            if (!shadow.camera.intersects(ox,oy,oz,
                    ox+net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion.REGION_WIDTH_M,
                    oy+net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion.REGION_HEIGHT_M,
                    oz+net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion.REGION_LENGTH_M,shadow.context)) continue;
            ChunkRenderList list = null;
            for (int index = 0; index < 256; index++) {
                if ((region.getSectionFlags(index) & 1) == 0) continue;
                int x = region.getOriginX() + ((index >> 5) & 7) * 16;
                int y = region.getOriginY() + (index & 3) * 16;
                int z = region.getOriginZ() + ((index >> 2) & 7) * 16;
                if (shadow.camera.intersects(x, y, z, shadow.context)) {
                    if(list==null){list=storage.computeIfAbsent(region,ChunkRenderList::new);list.reset(manager.getFrame());}
                    list.add(index); shadow.casterSections++;
                }
            }
            if (list != null) lists.add(list);
        }
        storage.keySet().retainAll(resident);
        }
        var matrices = new ChunkRenderMatrices(shadow.context.projection(), shadow.context.view());
        var fog = shadow.context.fogColor(); var distances = shadow.context.fogDistances();
        var nativeFog = new FogParameters(fog.x, fog.y, fog.z, fog.w, distances.x, distances.y, distances.z, distances.w);
        var uniforms = access.lumen$uniforms();
        var position = shadow.context.camera();
        var transform = new CameraTransform(position.x, position.y, position.z);
        updateUniforms(uniforms, matrices, nativeFog, transform);
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        // Region mixin routes these invalidations and preparation to shadow-owned batches.
        var drawFlags=((org.enyo.lumen.mixin.client.SodiumDrawFlagsAccessor)manager.getChunkRenderer()).lumen$drawFlags();
        if(savedDrawFlags==null||savedDrawFlags.length!=drawFlags.length){savedDrawFlags=new boolean[drawFlags.length];shadowDrawFlags=new boolean[drawFlags.length];}
        System.arraycopy(drawFlags,0,savedDrawFlags,0,drawFlags.length);
        try {
            if(reuse)System.arraycopy(shadowDrawFlags,0,drawFlags,0,drawFlags.length);
            else {
            lists.forEach(list -> list.getRegion().clearAllCachedBatches());
            // prepare() builds every terrain pass. Keep these batches through translucency.
            manager.getChunkRenderer().prepare(iterable, transform, true);
            if(org.enyo.lumen.client.dev.RenderPerformanceProbe.ENABLED)org.enyo.lumen.client.dev.RenderPerformanceProbe.shadowPreparations++;
            System.arraycopy(drawFlags,0,shadowDrawFlags,0,drawFlags.length);
            preparation.prepared(manager,ShadowBatchEpoch.revision());
            }
            // Sodium 0.9.2 for 26.3 draws into a supplied pass; no OIT stage selects its classic path.
            try (var renderPass = shadow.pass(RenderSystem.getDevice().createCommandEncoder())) {
                RenderSystem.bindDefaultUniforms(renderPass);
                for (var pass : shadow.translucent()?List.of(DefaultTerrainRenderPasses.TRANSLUCENT):List.of(DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT)) {
                    // Translucent meshes may use local sorted indices. The renderer's
                    // boolean selects those indices; face culling is disabled separately.
                    manager.getChunkRenderer().render(matrices, iterable, pass, transform, nativeFog, pass.isTranslucent(), renderPass, sampler, uniforms.getUniformBuffer(), uniforms.getSectionTimeInfo(), null);
                }
            }
        } finally {
            System.arraycopy(savedDrawFlags,0,drawFlags,0,drawFlags.length);
        }
    }
    void finish(){
        preparation.finish();
        lists.forEach(list -> list.getRegion().clearAllCachedBatches());
    }

    /**
     * Sodium 0.9.3 added the camera to UniformBufferManager.update (its terrain shader now subtracts
     * the camera's sub-block offset, u_CameraOffset); 0.9.2 takes matrices and fog only. The right
     * overload is found once; a constant method handle costs the same as a direct call.
     */
    private static final java.lang.invoke.MethodHandle UPDATE = findUpdate();
    private static java.lang.invoke.MethodHandle findUpdate() {
        var lookup = java.lang.invoke.MethodHandles.publicLookup();
        Class<?> owner = net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager.class;
        try {
            return lookup.findVirtual(owner, "update", java.lang.invoke.MethodType.methodType(void.class, ChunkRenderMatrices.class, FogParameters.class, CameraTransform.class));
        } catch (ReflectiveOperationException olderSodium) {
            try {
                var update = lookup.findVirtual(owner, "update", java.lang.invoke.MethodType.methodType(void.class, ChunkRenderMatrices.class, FogParameters.class));
                return java.lang.invoke.MethodHandles.dropArguments(update, 3, CameraTransform.class);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Unsupported Sodium version: UniformBufferManager.update not found", e);
            }
        }
    }
    private static void updateUniforms(net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager uniforms,
            ChunkRenderMatrices matrices, FogParameters fog, CameraTransform transform) {
        try {
            UPDATE.invokeExact(uniforms, matrices, fog, transform);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }
}
