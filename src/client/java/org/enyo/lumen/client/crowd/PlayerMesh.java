package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import org.enyo.lumen.mixin.client.CrowdModelPartAccess;
import org.enyo.lumen.mixin.client.CrowdPoseAccess;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * A model's geometry uploaded once in part-local space. Each vertex carries its part index (in
 * the UV2 slot); per frame only one model and one normal matrix per part are sent per instance.
 */
final class PlayerMesh implements InstanceMesh, AutoCloseable {
    private static final Map<Model<?>, PlayerMesh> CACHE = new WeakHashMap<>();
    private static final net.minecraft.resources.Identifier SHADER =
            net.minecraft.resources.Identifier.fromNamespaceAndPath("lumen", "core/crowd_instanced_player");
    /** Texels per instance before the part data: atlas, light/overlay, tint. */
    static final int HEADER = 3;
    static final int PER_PART = 6;

    final ModelPart root;
    final ModelPart[] parts;
    private final Map<ModelPart, Integer> index = new IdentityHashMap<>();
    final GpuBuffer vertices;
    final int indexCount;
    final int stride;

    static PlayerMesh of(Model<?> model) {
        PlayerMesh mesh = CACHE.get(model);
        if (mesh == null) CACHE.put(model, mesh = new PlayerMesh(model));
        return mesh;
    }

    private PlayerMesh(Model<?> model) {
        root = model.root();
        List<ModelPart> all = model.allParts();
        parts = all.toArray(ModelPart[]::new);
        for (int i = 0; i < parts.length; i++) index.put(parts[i], i);
        stride = HEADER + parts.length * PER_PART;
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 16)) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
            int quads = 0;
            for (int i = 0; i < parts.length; i++) {
                for (ModelPart.Cube cube : ((CrowdModelPartAccess) (Object) parts[i]).lumenCrowd$cubes()) {
                    for (ModelPart.Polygon polygon : cube.polygons) {
                        var normal = polygon.normal();
                        for (ModelPart.Vertex vertex : polygon.vertices()) {
                            // Same local values Cube.compile feeds to the pose matrix. Light carries the part index.
                            builder.addVertex(vertex.worldX(), vertex.worldY(), vertex.worldZ(), -1, vertex.u(), vertex.v(),
                                    0, i, normal.x(), normal.y(), normal.z());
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
     * Writes one instance's part matrices exactly as ModelPart.render would compose them: the
     * submit pose, then translateAndRotate down the tree. Hidden or skipDraw parts get zero
     * matrices, which collapse their faces to a point (nothing drawn), as vanilla draws nothing.
     */
    void writeParts(PoseStack.Pose pose, float[] out, int offset, PoseStack scratch) {
        java.util.Arrays.fill(out, offset + HEADER * 4, offset + stride * 4, 0f);
        scratch.last().set(pose);
        walk(root, scratch, out, offset);
    }

    private void walk(ModelPart part, PoseStack stack, float[] out, int offset) {
        if (!part.visible) return;
        CrowdModelPartAccess access = (CrowdModelPartAccess) (Object) part;
        boolean hasCubes = !access.lumenCrowd$cubes().isEmpty();
        Map<String, ModelPart> children = access.lumenCrowd$children();
        if (!hasCubes && children.isEmpty()) return;
        stack.pushPose();
        part.translateAndRotate(stack);
        if (!part.skipDraw && hasCubes) {
            PoseStack.Pose pose = stack.last();
            int at = offset + (HEADER + index.get(part) * PER_PART) * 4;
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
        for (ModelPart child : children.values()) walk(child, stack, out, offset);
        stack.popPose();
    }

    @Override public GpuBuffer vertices() { return vertices; }
    @Override public int indexCount() { return indexCount; }
    @Override public int stride() { return stride; }
    @Override public net.minecraft.resources.Identifier vertexShader() { return SHADER; }

    @Override
    public void close() { vertices.close(); }
}
