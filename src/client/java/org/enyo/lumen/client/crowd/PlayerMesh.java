package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.PrimitiveTopology;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import org.enyo.lumen.mixin.client.CrowdModelPartAccess;
import org.enyo.lumen.mixin.client.CrowdPoseAccess;
import org.jspecify.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

final class PlayerMesh implements InstanceMesh, AutoCloseable {
    private static final Map<Model<?>, PlayerMesh> CACHE = new WeakHashMap<>();
    /** Every mesh not yet closed. A mesh whose model was collected (resource reload) drops out of CACHE but not this. */
    private static final Map<PlayerMesh, Boolean> LIVE = new IdentityHashMap<>();
    private static final net.minecraft.resources.Identifier SHADER =
            net.minecraft.resources.Identifier.fromNamespaceAndPath("lumen", "core/crowd_instanced_player");

    static final int HEADER = 3;
    static final int PER_PART = 6;

    static final int POSE_PARTS = 15;

    static final int POSE_STRIDE = POSE_PARTS * PER_PART;
    private static final Map<String, Integer> SLOTS = new HashMap<>();

    private static final Map<Model<?>, Boolean> UNFIT = new WeakHashMap<>();

    final ModelPart root;

    private final Map<ModelPart, Integer> slot = new IdentityHashMap<>();

    private final Map<String, ModelPart> byPath = new HashMap<>();

    private final List<String> drawnPaths = new ArrayList<>();
    private final Map<PlayerMesh, Boolean> sharesWith = new IdentityHashMap<>();
    final GpuBuffer vertices;
    final int indexCount;

    static @Nullable PlayerMesh of(Model<?> model) {
        PlayerMesh mesh = CACHE.get(model);
        if (mesh != null) return mesh;
        if (UNFIT.containsKey(model)) return null;
        Map<ModelPart, String> paths = new IdentityHashMap<>();
        collect(model.root(), "", paths);
        int needed = 0;
        Set<String> unseen = null;
        for (Map.Entry<ModelPart, String> e : paths.entrySet()) {
            if (((CrowdModelPartAccess) (Object) e.getKey()).lumenCrowd$cubes().isEmpty()) continue;
            String path = e.getValue();
            if (!SLOTS.containsKey(path)) {
                if (unseen == null) unseen = new HashSet<>();
                if (unseen.add(path) && SLOTS.size() + ++needed > POSE_PARTS) {
                    UNFIT.put(model, Boolean.TRUE);
                    return null;
                }
            }
        }
        CACHE.put(model, mesh = new PlayerMesh(model, paths));
        LIVE.put(mesh, Boolean.TRUE);
        return mesh;
    }

    /**
     * Removes and returns meshes whose model has been garbage collected. The caller must drop everything that
     * still refers to them, then close them.
     */
    static List<PlayerMesh> takeOrphans() {
        if (LIVE.size() == CACHE.size()) return List.of();
        Map<PlayerMesh, Boolean> cached = new IdentityHashMap<>();
        for (PlayerMesh mesh : CACHE.values()) cached.put(mesh, Boolean.TRUE);
        List<PlayerMesh> orphans = new ArrayList<>();
        for (PlayerMesh mesh : LIVE.keySet()) if (!cached.containsKey(mesh)) orphans.add(mesh);
        for (PlayerMesh orphan : orphans) LIVE.remove(orphan);
        for (PlayerMesh mesh : LIVE.keySet()) for (PlayerMesh orphan : orphans) mesh.sharesWith.remove(orphan);
        return orphans;
    }

    private static void collect(ModelPart part, String path, Map<ModelPart, String> out) {
        out.put(part, path);
        for (Map.Entry<String, ModelPart> child : ((CrowdModelPartAccess) (Object) part).lumenCrowd$children().entrySet()) {
            collect(child.getValue(), path.isEmpty() ? child.getKey() : path + "/" + child.getKey(), out);
        }
    }

    private PlayerMesh(Model<?> model, Map<ModelPart, String> paths) {
        root = model.root();
        for (Map.Entry<ModelPart, String> e : paths.entrySet()) byPath.put(e.getValue(), e.getKey());
        List<ModelPart> all = model.allParts();
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 16)) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            int quads = 0;
            for (ModelPart part : all) {
                List<ModelPart.Cube> cubes = ((CrowdModelPartAccess) (Object) part).lumenCrowd$cubes();
                if (cubes.isEmpty()) { slot.put(part, -1); continue; }
                String path = paths.get(part);
                int s = SLOTS.computeIfAbsent(path, p -> SLOTS.size());
                slot.put(part, s);
                drawnPaths.add(path);
                for (ModelPart.Cube cube : cubes) {
                    for (ModelPart.Polygon polygon : cube.polygons) {
                        var normal = polygon.normal();
                        for (ModelPart.Vertex vertex : polygon.vertices()) {

                            builder.addVertex(vertex.worldX(), vertex.worldY(), vertex.worldZ(), -1, vertex.u(), vertex.v(),
                                    0, s, normal.x(), normal.y(), normal.z());
                        }
                        quads++;
                    }
                }
            }
            indexCount = quads * 6;
            try (MeshData mesh = builder.buildOrThrow()) {
                vertices = RenderSystem.getDevice().createBuffer(() -> "Lumen crowd instanced player mesh",
                        GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
            }
        }
    }

    boolean sharesPoseWith(PlayerMesh body) {
        if (body == this) return true;
        Boolean cached = sharesWith.get(body);
        if (cached != null) return cached;
        boolean ok = true;
        for (String path : drawnPaths) {
            String at = "";
            if (!samePart(byPath.get(at), body.byPath.get(at))) { ok = false; break; }
            for (String name : path.split("/")) {
                at = at.isEmpty() ? name : at + "/" + name;
                if (!samePart(byPath.get(at), body.byPath.get(at))) { ok = false; break; }
            }
            if (!ok) break;

            if (((CrowdModelPartAccess) (Object) body.byPath.get(path)).lumenCrowd$cubes().isEmpty()) { ok = false; break; }
        }
        sharesWith.put(body, ok);
        return ok;
    }

    private static boolean samePart(@Nullable ModelPart a, @Nullable ModelPart b) {
        return a != null && b != null && a.getInitialPose().equals(b.getInitialPose()) && a.skipDraw == b.skipDraw;
    }

    void writePose(PoseStack.Pose pose, float[] out, int offset, PoseStack scratch) {
        writePose(pose, out, offset, scratch, root, slot);
    }

    static void writePose(PoseStack.Pose pose, float[] out, int offset, PoseStack scratch, ModelPart root, Map<ModelPart, Integer> slots) {
        java.util.Arrays.fill(out, offset, offset + POSE_STRIDE * 4, 0f);
        scratch.last().set(pose);
        walk(root, slots, scratch, out, offset);
    }

    static int slotFor(String path) {
        Integer s = SLOTS.get(path);
        return s == null ? -1 : s;
    }

    int slotOf(ModelPart part) {
        Integer s = slot.get(part);
        return s == null ? -1 : s;
    }

    private static void walk(ModelPart part, Map<ModelPart, Integer> slot, PoseStack stack, float[] out, int offset) {
        if (!part.visible) return;
        CrowdModelPartAccess access = (CrowdModelPartAccess) (Object) part;
        boolean hasCubes = !access.lumenCrowd$cubes().isEmpty();
        Map<String, ModelPart> children = access.lumenCrowd$children();
        if (!hasCubes && children.isEmpty()) return;
        stack.pushPose();
        part.translateAndRotate(stack);
        if (!part.skipDraw && hasCubes) {
            PoseStack.Pose pose = stack.last();
            int at = offset + slot.get(part) * PER_PART * 4;
            Matrix4f m = pose.pose();
            out[at] = m.m00(); out[at + 1] = m.m10(); out[at + 2] = m.m20(); out[at + 3] = m.m30();
            out[at + 4] = m.m01(); out[at + 5] = m.m11(); out[at + 6] = m.m21(); out[at + 7] = m.m31();
            out[at + 8] = m.m02(); out[at + 9] = m.m12(); out[at + 10] = m.m22(); out[at + 11] = m.m32();
            Matrix3f n = pose.normal();
            boolean trusted = ((CrowdPoseAccess) (Object) pose).lumenCrowd$trustedNormals();
            out[at + 12] = n.m00(); out[at + 13] = n.m10(); out[at + 14] = n.m20(); out[at + 15] = trusted ? 1f : 0f;
            out[at + 16] = n.m01(); out[at + 17] = n.m11(); out[at + 18] = n.m21();
            out[at + 20] = n.m02(); out[at + 21] = n.m12(); out[at + 22] = n.m22();
        }
        for (ModelPart child : children.values()) walk(child, slot, stack, out, offset);
        stack.popPose();
    }

    int[] drawnSlots() {
        return drawnPaths.stream().mapToInt(SLOTS::get).toArray();
    }

    @Override public GpuBuffer vertices() { return vertices; }
    @Override public int indexCount() { return indexCount; }
    @Override public int stride() { return HEADER; }
    @Override public net.minecraft.resources.Identifier vertexShader() { return SHADER; }
    @Override public boolean usesPoses() { return true; }

    private final LayerMesh[] layers = new LayerMesh[LayerMesh.Type.values().length];

    LayerMesh layer(LayerMesh.Type type) {
        LayerMesh m = layers[type.ordinal()];
        return m != null ? m : (layers[type.ordinal()] = new LayerMesh(this, type));
    }

    @Override
    public void close() { vertices.close(); }
}
