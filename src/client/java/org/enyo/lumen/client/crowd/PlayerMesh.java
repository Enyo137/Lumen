package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import org.enyo.lumen.mixin.client.CrowdModelPartAccess;
import org.enyo.lumen.mixin.client.CrowdPoseAccess;
import org.jspecify.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * A model's geometry uploaded once in part-local space. Each vertex carries its part's pose slot
 * (in the UV2 slot). Part matrices live in a per-frame pose table, not in the instance: slots are
 * assigned by part path ("left_arm/left_sleeve"), shared by every player model, so a body and the
 * armour pieces posed from the same render state can all read one pose record.
 */
final class PlayerMesh implements InstanceMesh, AutoCloseable {
    private static final Map<Model<?>, PlayerMesh> CACHE = new WeakHashMap<>();
    private static final net.minecraft.resources.Identifier SHADER =
            net.minecraft.resources.Identifier.fromNamespaceAndPath("lumen", "core/crowd_instanced_player");
    /** Texels per instance: atlas origin/scale + pose index, light/overlay, tint. */
    static final int HEADER = 3;
    static final int PER_PART = 6;
    /** Pose slots per record. A vanilla player model has 12 parts with cubes; the cape model adds body/cape, the shield model plate and handle. */
    static final int POSE_PARTS = 15;
    /** Texels per pose record. */
    static final int POSE_STRIDE = POSE_PARTS * PER_PART;
    private static final Map<String, Integer> SLOTS = new HashMap<>();
    /** Models whose parts don't fit the shared slots: always vanilla. */
    private static final Map<Model<?>, Boolean> UNFIT = new WeakHashMap<>();

    final ModelPart root;
    /** Pose slot per part, -1 for parts without cubes. */
    private final Map<ModelPart, Integer> slot = new IdentityHashMap<>();
    /** Part path -> part, for comparing two meshes' trees. */
    private final Map<String, ModelPart> byPath = new HashMap<>();
    /** Paths of the parts with cubes. */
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
        for (Map.Entry<ModelPart, String> e : paths.entrySet()) {
            if (((CrowdModelPartAccess) (Object) e.getKey()).lumenCrowd$cubes().isEmpty()) continue;
            if (!SLOTS.containsKey(e.getValue()) && SLOTS.size() >= POSE_PARTS) {
                UNFIT.put(model, Boolean.TRUE);
                return null;
            }
        }
        CACHE.put(model, mesh = new PlayerMesh(model, paths));
        return mesh;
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
                            // Same local values Cube.compile feeds to the pose matrix. Light carries the pose slot.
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

    /**
     * True when this mesh (an armour model) posed from a render state gets exactly the part
     * matrices that {@code body} posed from the same state and submit pose gets: every part this
     * mesh draws exists in the body, and every part on its path, from the root down, has the same
     * initial pose and skipDraw flag in both. Both are exact PlayerModels, so setupAnim sets the
     * same values from the same state on top of identical initial poses.
     */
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
            // The body must draw it too, or its pose record holds no matrix for that slot.
            if (((CrowdModelPartAccess) (Object) body.byPath.get(path)).lumenCrowd$cubes().isEmpty()) { ok = false; break; }
        }
        sharesWith.put(body, ok);
        return ok;
    }

    private static boolean samePart(@Nullable ModelPart a, @Nullable ModelPart b) {
        return a != null && b != null && a.getInitialPose().equals(b.getInitialPose()) && a.skipDraw == b.skipDraw;
    }

    /**
     * Writes one pose record (POSE_STRIDE texels) exactly as ModelPart.render would compose the
     * matrices: the submit pose, then translateAndRotate down the tree. Hidden or skipDraw parts
     * get zero matrices, which collapse their faces to a point (nothing drawn), as vanilla draws nothing.
     */
    void writePose(PoseStack.Pose pose, float[] out, int offset, PoseStack scratch) {
        writePose(pose, out, offset, scratch, root, slot);
    }

    /** As above, walking a worker's copy of the model (its root and the slot of each copied part). */
    static void writePose(PoseStack.Pose pose, float[] out, int offset, PoseStack scratch, ModelPart root, Map<ModelPart, Integer> slots) {
        java.util.Arrays.fill(out, offset, offset + POSE_STRIDE * 4, 0f);
        scratch.last().set(pose);
        walk(root, slots, scratch, out, offset);
    }

    /** The shared pose slot of a part path ("body", "head", "right_leg"), -1 if no mesh has it yet. */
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
    /** This mesh drawn as a layer: sprite-mapped (trims, shields, patterns), or with the glint stage. */
    LayerMesh layer(LayerMesh.Type type) {
        LayerMesh m = layers[type.ordinal()];
        return m != null ? m : (layers[type.ordinal()] = new LayerMesh(this, type));
    }

    @Override
    public void close() { vertices.close(); }
}
