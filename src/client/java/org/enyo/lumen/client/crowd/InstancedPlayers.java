package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;

import org.enyo.lumen.mixin.client.CrowdRenderSetupAccess;
import org.enyo.lumen.mixin.client.CrowdRenderTypeStateAccess;
import org.enyo.lumen.mixin.client.CrowdTextureBindingAccess;
import org.jspecify.annotations.Nullable;

/**
 * GPU-instanced player bodies. During feature preparation each eligible player model submit is
 * posed by the vanilla setupAnim and reduced to per-part matrices plus light, overlay, tint and
 * skin atlas slot. Its vertices are never built on the CPU; instead each batch is one instanced
 * draw of a static mesh. Anything not exactly a vanilla PlayerModel with a 64x64 skin on the
 * entity solid/cutout/translucent pipelines stays on the vanilla path.
 */
public final class InstancedPlayers {
    enum Kind { SOLID, CUTOUT, TRANSLUCENT }

    private record BatchKey(Kind kind, PlayerMesh mesh) {}

    private static final class Batch {
        final Kind kind;
        final PlayerMesh mesh;
        final RenderType renderType;
        float[] data = new float[0];
        float[] distance = new float[0];
        int count;
        @Nullable PreparedRenderType prepared;
        @Nullable MappableRingBuffer buffer;
        int[] order = new int[0];

        final RenderPipeline pipeline;

        Batch(Kind kind, PlayerMesh mesh, RenderType renderType, RenderPipeline pipeline) {
            this.pipeline = pipeline;
            this.kind = kind;
            this.mesh = mesh;
            this.renderType = renderType;
        }

        int reserve(float distanceSq) {
            int floats = mesh.stride * 4;
            if ((count + 1) * floats > data.length) {
                data = java.util.Arrays.copyOf(data, Math.max(floats * 64, data.length * 2));
                distance = java.util.Arrays.copyOf(distance, Math.max(64, distance.length * 2));
            }
            distance[count] = distanceSq;
            return count++ * floats;
        }
    }

    /** One prepared frame's batches; drawn by that frame's execute calls. */
    public static final class Frame {
        private final Map<BatchKey, Batch> batches = new HashMap<>();
        private boolean solidDrawn, translucentDrawn;
    }

    private static final Map<BatchKey, MappableRingBuffer> BUFFERS = new HashMap<>();
    private static final Map<RenderPipeline, RenderPipeline> PIPELINES = new IdentityHashMap<>();
    private static final PoseStack SCRATCH = new PoseStack();
    private static @Nullable Frame preparing;
    public static long instancesLastFrame;
    public static boolean DEBUG_ONCE;

    public static boolean enabled() { return CrowdOptions.INSTANCING; }

    /** FeatureRenderDispatcher.prepareFrame start. */
    public static void beginPrepare() {
        preparing = enabled() ? new Frame() : null;
    }

    /**
     * Render thread, during feature preparation. Takes the submit if it can be instanced
     * (returns true, vanilla must then skip it), otherwise returns false and changes nothing.
     */
    public static boolean tryAccept(ModelFeatureRenderer.Submit<?> submit) {
        Frame frame = preparing;
        if (frame == null || submit.sheetedDecalPose() != null || submit.uvMapping() != null) return false;
        // A Lumen pack (or the shadow pass) draws entities with its own programs: leave those vanilla.
        if (org.enyo.lumen.client.render.GeometryHooks.active(org.enyo.lumen.client.render.GeometryStage.ENTITY)
                || org.enyo.lumen.client.render.GeometryHooks.active(org.enyo.lumen.client.render.GeometryStage.ENTITY_TRANSLUCENT)) return false;
        Model<?> model = submit.model();
        if (model.getClass() != PlayerModel.class) return false;
        RenderType type = submit.renderType();
        CrowdRenderSetupAccess setup = (CrowdRenderSetupAccess) (Object) ((CrowdRenderTypeStateAccess) type).lumenCrowd$state();
        Kind kind = kindOf(setup.lumenCrowd$pipeline());
        if (kind == null) return false;
        if (kind == Kind.TRANSLUCENT && Minecraft.getInstance().gameRenderer.useImprovedTransparency()) return false;
        Map<String, ?> textures = setup.lumenCrowd$textures();
        if (textures.size() != 1 || !(textures.get("Sampler0") instanceof CrowdTextureBindingAccess binding)) return false;
        Identifier location = binding.lumenCrowd$location();
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(location);
        GpuTexture gpu = texture.getTexture();
        if (gpu == null) return false;
        int slot = SkinAtlas.slot(gpu);
        if (slot < 0) return false;

        PlayerMesh mesh = PlayerMesh.of(model);
        RenderPipeline vanillaPipeline = setup.lumenCrowd$pipeline();
        Batch batch = frame.batches.computeIfAbsent(new BatchKey(kind, mesh), key -> new Batch(kind, mesh, type, vanillaPipeline));
        setupAnim(submit);
        int at = batch.reserve(submit.distanceToCameraSq());
        float[] out = batch.data;
        out[at] = SkinAtlas.u(slot);
        out[at + 1] = SkinAtlas.v(slot);
        out[at + 2] = SkinAtlas.scale();
        out[at + 3] = 0;
        int light = submit.lightCoords(), overlay = submit.overlayCoords();
        out[at + 4] = (short) (light & 0xFFFF);
        out[at + 5] = (short) (light >> 16 & 0xFFFF);
        out[at + 6] = (short) (overlay & 0xFFFF);
        out[at + 7] = (short) (overlay >> 16 & 0xFFFF);
        int color = submit.tintedColor();
        out[at + 8] = (color >> 16 & 255) / 255f;
        out[at + 9] = (color >> 8 & 255) / 255f;
        out[at + 10] = (color & 255) / 255f;
        out[at + 11] = (color >>> 24) / 255f;
        mesh.writeParts(submit.pose(), out, at, SCRATCH);
        return true;
    }

    private static <S> void setupAnim(ModelFeatureRenderer.Submit<S> submit) {
        Model<? super S> model = submit.model();
        model.setupAnim(submit.state());
    }

    private static @Nullable Kind kindOf(RenderPipeline pipeline) {
        if (pipeline == RenderPipelines.ENTITY_SOLID) return Kind.SOLID;
        if (pipeline == RenderPipelines.ENTITY_CUTOUT) return Kind.CUTOUT;
        if (pipeline == RenderPipelines.ENTITY_TRANSLUCENT) return Kind.TRANSLUCENT;
        return null;
    }

    /** End of preparation, outside any render pass: upload instance data and prepare render state. */
    public static @Nullable Frame finishPrepare() {
        Frame frame = preparing;
        preparing = null;
        if (frame == null || frame.batches.isEmpty()) return null;
        long total = 0;
        for (Map.Entry<BatchKey, Batch> entry : frame.batches.entrySet()) {
            Batch batch = entry.getValue();
            total += batch.count;
            int floats = batch.mesh.stride * 4;
            // Translucent instances are drawn back to front, like vanilla's distance-sorted submits.
            if (batch.order.length < batch.count) batch.order = new int[Math.max(64, batch.count * 2)];
            for (int i = 0; i < batch.count; i++) batch.order[i] = i;
            if (batch.kind == Kind.TRANSLUCENT) {
                float[] d = batch.distance;
                it.unimi.dsi.fastutil.ints.IntArrays.mergeSort(batch.order, 0, batch.count, (a, b) -> {
                    int byDistance = Float.compare(d[b], d[a]);
                    return byDistance != 0 ? byDistance : Integer.compare(a, b);
                });
            }
            int bytes = batch.count * floats * 4;
            MappableRingBuffer ring = BUFFERS.get(entry.getKey());
            if (ring == null || ring.size() < bytes) {
                if (ring != null) ring.close();
                int size = Math.max(1 << 16, Integer.highestOneBit(Math.max(1, bytes - 1)) << 1);
                ring = new MappableRingBuffer(() -> "Lumen crowd player instances", 256 | 2, size);
                BUFFERS.put(entry.getKey(), ring);
            } else {
                ring.rotate();
            }
            try (GpuBufferSlice.MappedView view = ring.currentBuffer().slice(0L, bytes).map(false, true)) {
                FloatBuffer target = view.data().order(ByteOrder.nativeOrder()).asFloatBuffer();
                for (int i = 0; i < batch.count; i++) target.put(batch.data, batch.order[i] * floats, floats);
            }
            batch.buffer = ring;
            batch.prepared = batch.renderType.prepare();
            RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).getBuffer(batch.mesh.indexCount);
        }
        instancesLastFrame = total;
        if (DEBUG_ONCE) {
            DEBUG_ONCE = false;
            for (Map.Entry<BatchKey, Batch> e : frame.batches.entrySet()) {
                Batch b = e.getValue();
                float[] d = b.data;
                org.slf4j.LoggerFactory.getLogger("lumen").info("DEBUG batch {} parts={} stride={} count={} indexCount={} header={} part0={}",
                        b.kind, b.mesh.parts.length, b.mesh.stride, b.count, b.mesh.indexCount,
                        java.util.Arrays.toString(java.util.Arrays.copyOf(d, 12)),
                        java.util.Arrays.toString(java.util.Arrays.copyOfRange(d, 12, 36)));
            }
        }
        return frame;
    }

    /** After the solid phase of a prepared frame. */
    public static void drawSolid(@Nullable Frame frame, RenderPass pass) {
        if (frame == null || frame.solidDrawn) return;
        frame.solidDrawn = true;
        for (Batch batch : frame.batches.values()) if (batch.kind != Kind.TRANSLUCENT) draw(batch, pass);
    }

    /** With translucent models of a prepared frame. */
    public static void drawTranslucent(@Nullable Frame frame, RenderPass pass) {
        if (frame == null || frame.translucentDrawn) return;
        frame.translucentDrawn = true;
        for (Batch batch : frame.batches.values()) if (batch.kind == Kind.TRANSLUCENT) draw(batch, pass);
    }

    private static void draw(Batch batch, RenderPass pass) {
        PreparedRenderType prepared = batch.prepared;
        if (prepared == null || batch.buffer == null || batch.count == 0) return;
        pass.pushDebugGroup(() -> "Lumen crowd instanced players " + batch.kind);
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipelineFor(batch.pipeline, batch.mesh.stride)));
        if (prepared.scissorState().enabled()) {
            pass.enableScissor(prepared.scissorState().x(), prepared.scissorState().y(), prepared.scissorState().width(), prepared.scissorState().height());
        }
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", prepared.dynamicTransforms());
        for (PreparedRenderType.Texture texture : prepared.textures()) {
            pass.setUniform(texture.name(), "Sampler0".equals(texture.name()) ? SkinAtlas.view() : texture.textureView(), texture.sampler());
        }
        pass.setUniform("ActorbotInstances", batch.buffer.currentBuffer());
        pass.setVertexBuffer(0, batch.mesh.vertices.slice());
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        pass.setIndexBuffer(indices.getBuffer(), indices.type());
        pass.drawIndexed(batch.mesh.indexCount, batch.count, 0, 0, 0);
        pass.popDebugGroup();
    }

    /** The vanilla pipeline with only the vertex shader swapped and the instance buffer added. */
    private static RenderPipeline pipelineFor(RenderPipeline original, int stride) {
        return PIPELINES.computeIfAbsent(original, o -> {
            RenderPipeline.Builder builder = RenderPipeline.builder()
                    .withLocation(Identifier.fromNamespaceAndPath("lumen",
                            "crowd/instanced/" + o.getLocation().getPath().replace('/', '_')))
                    .withVertexShader(Identifier.fromNamespaceAndPath("lumen", "core/crowd_instanced_player"))
                    .withFragmentShader(o.getShaders().get(ShaderType.FRAGMENT))
                    .withPolygonMode(o.getPolygonMode())
                    .withCull(o.isCull())
                    .withShaderDefine("ACTORBOT_STRIDE", stride);
            for (String flag : o.getShaderDefines().flags()) builder.withShaderDefine(flag);
            for (Map.Entry<String, String> e : o.getShaderDefines().values().entrySet()) {
                try { builder.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue())); }
                catch (NumberFormatException notInt) {
                    try { builder.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue())); }
                    catch (NumberFormatException ignored) { }
                }
            }
            for (BindGroupLayout layout : o.getBindGroupLayouts()) builder.withBindGroupLayout(layout);
            builder.withBindGroupLayout(BindGroupLayout.builder().withUniform("ActorbotInstances", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT).build());
            List<ColorTargetState> targets = o.getColorTargetStates();
            for (int i = 0; i < targets.size(); i++) {
                if (targets.get(i) != null) builder.withColorTargetState(i, targets.get(i));
                else builder.withUnusedColorTargetState(i);
            }
            builder.withDepthStencilState(o.getDepthStencilState());
            List<VertexFormat> bindings = o.getVertexFormatBindings();
            for (int i = 0; i < bindings.size(); i++) if (bindings.get(i) != null) builder.withVertexBinding(i, bindings.get(i));
            builder.withPrimitiveTopology(o.getPrimitiveTopology());
            return builder.build();
        });
    }

    private InstancedPlayers() {}
}
