package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.mixin.client.CrowdPoseAccess;
import org.enyo.lumen.mixin.client.CrowdRenderSetupAccess;
import org.enyo.lumen.mixin.client.CrowdRenderTypeStateAccess;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

/**
 * One baked item quad list (a held sword, say) uploaded once in item space, exactly the values
 * VertexConsumer.putBakedQuad reads: quad positions, UVs and the face's unit normal. The
 * tint layer each quad uses is stored in the overlay slot (0 = untinted). Per instance only the
 * pose, light, overlay and tint colours are sent.
 *
 * <p>Instance layout: 0..2 model rows, 3..5 normal rows (row 3 .w = trusted normals),
 * 6 light uv (xy) and overlay uv (zw), 7 + k tint colour of layer k.
 */
final class ItemMesh implements InstanceMesh, AutoCloseable {
    static final int HEADER = 7;
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("lumen", "core/crowd_instanced_item");
    private static final Object REJECTED = new Object();
    /**
     * Keyed by the quads themselves (baked quads are shared until a resource reload). Minecraft 26.2
     * gives every holder's render state its own quad list, refilled in place, so list identity alone
     * would make one mesh per bot; equal contents share one mesh.
     */
    private static final Map<Object, Object[]> CACHE = new java.util.HashMap<>();
    /** The cached key per meshes array: Seen entries share its quads instead of copying them. */
    private static final Map<Object[], BakedQuad[]> KEY_OF = new IdentityHashMap<>();
    /** Looks the cache up straight from a live list, without copying it (most lookups find an entry). */
    private static final Probe PROBE = new Probe();
    private static final int CACHE_LIMIT = 4096;
    /** Fast path per list: the contents it had when last looked up, and their meshes. Never owns meshes. */
    private static final Map<List<BakedQuad>, Seen> SEEN = new IdentityHashMap<>();
    private static final int SEEN_LIMIT = 16384;
    /** Fast-path entries not looked up for this many frames are dropped (holders of players who left). */
    private static final int SEEN_MAX_AGE = 256;
    /** Mid-frame, past this many meshes new item models stay vanilla (trim can only clear between frames). */
    private static final int CACHE_HARD_LIMIT = CACHE_LIMIT * 2;
    private static int frame;
    private static final class Seen {
        BakedQuad[] quads;
        Object[] byFoil;
        int lastFrame;
        Seen(BakedQuad[] quads, Object[] byFoil) { this.quads = quads; this.byFoil = byFoil; this.lastFrame = frame; }
    }

    /** Element identity, in order. */
    private static final class QuadsKey {
        final BakedQuad[] quads;
        final int hash;
        QuadsKey(BakedQuad[] quads, int hash) {
            this.quads = quads;
            this.hash = hash;
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object o) {
            if (o instanceof Probe p) return p.equals(this);
            if (!(o instanceof QuadsKey k) || k.hash != hash || k.quads.length != quads.length) return false;
            for (int i = 0; i < quads.length; i++) if (k.quads[i] != quads[i]) return false;
            return true;
        }
    }

    /** A lookup-only key over a live list; equal to the QuadsKey of the same quads. Never stored. */
    private static final class Probe {
        List<BakedQuad> quads;
        int hash;
        Probe set(List<BakedQuad> list) {
            quads = list;
            hash = hash(list);
            return this;
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object o) {
            return o instanceof QuadsKey k && k.hash == hash && same(k.quads, quads);
        }
    }

    private static int hash(List<BakedQuad> quads) {
        int h = quads.size();
        for (int i = 0, n = quads.size(); i < n; i++) h = h * 31 + System.identityHashCode(quads.get(i));
        return h;
    }

    private static boolean same(BakedQuad[] seen, List<BakedQuad> quads) {
        if (seen.length != quads.size()) return false;
        for (int i = 0; i < seen.length; i++) if (seen[i] != quads.get(i)) return false;
        return true;
    }

    private static Object @Nullable [] byFoil(List<BakedQuad> quads) {
        Seen seen = SEEN.get(quads);
        if (seen != null && same(seen.quads, quads)) {
            seen.lastFrame = frame;
            return seen.byFoil;
        }
        Probe probe = PROBE.set(quads);
        Object[] byFoil = CACHE.get(probe);
        BakedQuad[] snapshot;
        if (byFoil == null) {
            if (CACHE.size() >= CACHE_HARD_LIMIT) { probe.quads = null; return null; }
            snapshot = quads.toArray(new BakedQuad[0]);
            CACHE.put(new QuadsKey(snapshot, probe.hash), byFoil = new Object[ItemStackRenderState.FoilType.values().length]);
            KEY_OF.put(byFoil, snapshot);
        } else {
            snapshot = KEY_OF.get(byFoil); // immutable: the cache key's own copy
        }
        probe.quads = null;
        if (seen != null) {
            // The same holder list, refilled with other quads: reuse its entry.
            seen.quads = snapshot;
            seen.byFoil = byFoil;
            seen.lastFrame = frame;
            return byFoil;
        }
        if (SEEN.size() >= SEEN_LIMIT) SEEN.clear(); // only the fast path; meshes stay in CACHE
        SEEN.put(quads, new Seen(snapshot, byFoil));
        return byFoil;
    }

    final RenderType renderType;
    final RenderPipeline pipeline;
    private final GpuBuffer vertices;
    private final int indexCount;
    /** Tint layers referenced by the quads. */
    final int tints;

    /** The mesh for these quads drawn with this foil, or null when they must stay vanilla. */
    static @Nullable ItemMesh of(List<BakedQuad> quads, ItemStackRenderState.FoilType foil) {
        // Never cleared here: batches of the frame being prepared may already use cached meshes (see trim).
        Object[] byFoil = byFoil(quads);
        if (byFoil == null) return null;
        Object mesh = byFoil[foil.ordinal()];
        if (mesh == null) {
            ItemMesh built = build(quads, foil);
            byFoil[foil.ordinal()] = mesh = built == null ? REJECTED : built;
        }
        return mesh == REJECTED ? null : (ItemMesh) mesh;
    }

    /** Render thread, at the start of a frame's preparation (no batch refers to a mesh then). */
    static void trim() {
        if (CACHE.size() >= CACHE_LIMIT) clear();
        if (++frame % SEEN_MAX_AGE == 0) SEEN.values().removeIf(seen -> frame - seen.lastFrame > SEEN_MAX_AGE);
    }

    /** Bumped whenever cached meshes are closed: crowd LOD snapshots from before then must not be drawn. */
    static int generation;

    private static void clear() {
        generation++;
        for (Object[] byFoil : CACHE.values()) {
            for (Object mesh : byFoil) if (mesh instanceof ItemMesh m) m.close();
        }
        CACHE.clear();
        KEY_OF.clear();
        SEEN.clear();
    }

    /**
     * Only the plain case is instanced: one cutout item render type for every quad (so drawing
     * order within the list is kept), no light emission, standard or no foil.
     */
    private static @Nullable ItemMesh build(List<BakedQuad> quads, ItemStackRenderState.FoilType foil) {
        // Minecraft 26.2 draws item glint as a separate foil pass, so glinted items stay vanilla.
        if (quads.isEmpty() || foil != ItemStackRenderState.FoilType.NONE) return null;
        RenderType type = null;
        int tints = 0;
        for (BakedQuad quad : quads) {
            BakedQuad.MaterialInfo material = quad.materialInfo();
            RenderType t = material.itemRenderType();
            if (type == null) type = t;
            else if (t != type) return null;
            if (material.lightEmission() != 0) return null;
            if (material.isTinted()) {
                if (material.tintIndex() < 0 || material.tintIndex() >= 8) return null;
                tints = Math.max(tints, material.tintIndex() + 1);
            }
        }
        CrowdRenderSetupAccess setup = (CrowdRenderSetupAccess) (Object) ((CrowdRenderTypeStateAccess) type).lumenCrowd$state();
        RenderPipeline pipeline = setup.lumenCrowd$pipeline();
        if (pipeline != RenderPipelines.ITEM_CUTOUT) return null;
        if (!setup.lumenCrowd$textures().containsKey("Sampler0")) return null;
        return new ItemMesh(quads, type, pipeline, tints);
    }

    private ItemMesh(List<BakedQuad> quads, RenderType renderType, RenderPipeline pipeline, int tints) {
        this.renderType = renderType;
        this.pipeline = pipeline;
        this.tints = tints;
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(quads.size() * 4 * DefaultVertexFormat.ENTITY.getVertexSize())) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            for (BakedQuad quad : quads) {
                BakedQuad.MaterialInfo material = quad.materialInfo();
                int tintSlot = material.isTinted() ? material.tintIndex() + 1 : 0;
                var normal = quad.direction().getUnitVec3f();
                for (int v = 0; v < 4; v++) {
                    var p = quad.position(v);
                    long uv = quad.packedUV(v);
                    builder.addVertex(p.x(), p.y(), p.z(), -1, UVPair.unpackU(uv), UVPair.unpackV(uv),
                            tintSlot, 0, normal.x(), normal.y(), normal.z());
                }
            }
            indexCount = quads.size() * 6;
            try (MeshData mesh = builder.buildOrThrow()) {
                vertices = RenderSystem.getDevice().createBuffer(() -> "Lumen crowd instanced item mesh",
                        GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
            }
        }
    }

    /** One instance: the submit's pose, light/overlay, and its tint layer colours (missing = white). */
    void write(PoseStack.Pose pose, int light, int overlay, int[] tintLayers, float[] out, int at) {
        Matrix4f m = pose.pose();
        out[at] = m.m00(); out[at + 1] = m.m10(); out[at + 2] = m.m20(); out[at + 3] = m.m30();
        out[at + 4] = m.m01(); out[at + 5] = m.m11(); out[at + 6] = m.m21(); out[at + 7] = m.m31();
        out[at + 8] = m.m02(); out[at + 9] = m.m12(); out[at + 10] = m.m22(); out[at + 11] = m.m32();
        Matrix3f n = pose.normal();
        boolean trusted = ((CrowdPoseAccess) (Object) pose).lumenCrowd$trustedNormals();
        out[at + 12] = n.m00(); out[at + 13] = n.m10(); out[at + 14] = n.m20(); out[at + 15] = trusted ? 1f : 0f;
        out[at + 16] = n.m01(); out[at + 17] = n.m11(); out[at + 18] = n.m21(); out[at + 19] = 0f;
        out[at + 20] = n.m02(); out[at + 21] = n.m12(); out[at + 22] = n.m22(); out[at + 23] = 0f;
        out[at + 24] = (short) (light & 0xFFFF);
        out[at + 25] = (short) (light >> 16 & 0xFFFF);
        out[at + 26] = (short) (overlay & 0xFFFF);
        out[at + 27] = (short) (overlay >> 16 & 0xFFFF);
        for (int k = 0; k < tints; k++) {
            int color = k < tintLayers.length ? tintLayers[k] : -1;
            int o = at + (HEADER + k) * 4;
            out[o] = (color >> 16 & 255) / 255f;
            out[o + 1] = (color >> 8 & 255) / 255f;
            out[o + 2] = (color & 255) / 255f;
            out[o + 3] = (color >>> 24) / 255f;
        }
    }

    @Override public GpuBuffer vertices() { return vertices; }
    @Override public int indexCount() { return indexCount; }
    @Override public int stride() { return HEADER + tints; }
    @Override public Identifier vertexShader() { return SHADER; }
    /** The entity layout the mesh is built in, also when drawn through the glint pipeline (POSITION_TEX). */
    @Override public boolean keepsEntityVertexFormat() { return true; }

    @Override
    public void close() { vertices.close(); }
}
