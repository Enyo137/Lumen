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
    static void render(ShadowRenderer shadow) {
        var world = SodiumWorldRenderer.instance();
        var access = (SodiumShadowAccessor)world;
        var manager = access.lumen$sections();
        if (manager == null) return;
        var lists = new ArrayList<ChunkRenderList>();
        for (var region : manager.regions.getLoadedRegions()) {
            var list = new ChunkRenderList(region);
            list.reset(manager.getFrame());
            for (int index = 0; index < 256; index++) {
                if ((region.getSectionFlags(index) & 1) == 0) continue;
                int x = region.getOriginX() + ((index >> 5) & 7) * 16;
                int y = region.getOriginY() + (index & 3) * 16;
                int z = region.getOriginZ() + ((index >> 2) & 7) * 16;
                if (shadow.camera.intersects(x, y, z, shadow.context)) { list.add(index); shadow.casterSections++; }
            }
            if (list.getSectionsWithGeometryCount() > 0) lists.add(list);
        }
        var matrices = new ChunkRenderMatrices(shadow.context.projection(), shadow.context.view());
        var fog = shadow.context.fogColor(); var distances = shadow.context.fogDistances();
        var nativeFog = new FogParameters(fog.x, fog.y, fog.z, fog.w, distances.x, distances.y, distances.z, distances.w);
        var uniforms = access.lumen$uniforms();
        uniforms.update(matrices, nativeFog);
        ChunkRenderListIterable iterable = reverse -> (reverse ? lists.reversed() : lists).iterator();
        var position = shadow.context.camera();
        var transform = new CameraTransform(position.x, position.y, position.z);
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        // Sodium caches batches per region. Shadow lists differ from scene lists;
        // retire those batches on both sides of this extra render invocation.
        lists.forEach(list -> list.getRegion().clearAllCachedBatches());
        try {
            // Sodium 0.9.2 for 26.3 builds draw batches (and applies face culling) in prepare().
            manager.getChunkRenderer().prepare(iterable, transform, true);
            // Sodium 0.9.2 for 26.3 draws into a supplied pass; no OIT stage selects its classic path.
            try (var renderPass = shadow.pass(RenderSystem.getDevice().createCommandEncoder())) {
                RenderSystem.bindDefaultUniforms(renderPass);
                for (var pass : shadow.translucent()?List.of(DefaultTerrainRenderPasses.TRANSLUCENT):List.of(DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT)) {
                    // Translucent meshes may use local sorted indices. The renderer's
                    // boolean selects those indices; face culling is disabled separately.
                    manager.getChunkRenderer().render(matrices, iterable, pass, transform, nativeFog, pass.isTranslucent(), renderPass, sampler, uniforms.getUniformBuffer(), uniforms.getSectionTimeInfo(), null);
                }
            }
        } finally { lists.forEach(list -> list.getRegion().clearAllCachedBatches()); }
    }
}
