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
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;

import org.enyo.lumen.mixin.client.CrowdPoseAccess;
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
    enum Kind { SOLID, CUTOUT, ARMOUR, ITEM, TRANSLUCENT }

    /**
     * Skins share one batch per pipeline and mesh through the atlas ({@code direct == null}).
     * Shared textures (armour) are bound as they are, one batch per render type.
     */
    private record BatchKey(RenderPipeline pipeline, InstanceMesh mesh, @Nullable RenderType direct) {}

    private record PipelineKey(RenderPipeline original, Identifier shader, int stride, boolean poses) {}

    /** One pose record to compute: a player model posed from a render state under a submit pose. */
    private record PoseJob(PlayerModel model, Object state, PoseStack.Pose pose, PlayerMesh mesh) {}

    /** An instance whose pose record is chosen at the end of preparation. */
    private record PendingPose(Batch batch, int at, PoseJob own) {}

    /** CPU-side instance arrays, kept per batch key across frames so they are not regrown each frame. */
    private static final class Scratch {
        float[] data = new float[0];
        float[] distance = new float[0];
        int[] order = new int[0];
    }

    private static final class Batch {
        final Kind kind;
        final InstanceMesh mesh;
        final RenderType renderType;
        final Scratch scratch;
        float[] data;
        int count;
        @Nullable PreparedRenderType prepared;
        @Nullable MappableRingBuffer buffer;

        final RenderPipeline pipeline;
        /** Sampler0 is replaced by the skin atlas. */
        final boolean atlas;

        Batch(Kind kind, InstanceMesh mesh, RenderType renderType, RenderPipeline pipeline, boolean atlas, Scratch scratch) {
            this.atlas = atlas;
            this.pipeline = pipeline;
            this.kind = kind;
            this.mesh = mesh;
            this.renderType = renderType;
            this.scratch = scratch;
            this.data = scratch.data;
        }

        int reserve(float distanceSq) {
            int floats = mesh.stride() * 4;
            if ((count + 1) * floats > data.length) {
                scratch.data = data = java.util.Arrays.copyOf(data, Math.max(floats * 64, data.length * 2));
            }
            if (kind == Kind.TRANSLUCENT) {
                if (count >= scratch.distance.length) scratch.distance = java.util.Arrays.copyOf(scratch.distance, Math.max(64, scratch.distance.length * 2));
                scratch.distance[count] = distanceSq;
            }
            return count++ * floats;
        }
    }

    /** One prepared frame's batches; drawn by that frame's execute calls. */
    public static final class Frame {
        // Insertion order follows vanilla's submit order, so coplanar layers (dyed leather base,
        // then overlay) are drawn in the same order and the later one wins the LEQUAL depth tie.
        private final Map<BatchKey, Batch> batches = new java.util.LinkedHashMap<>();
        private final List<PoseJob> jobs = new ArrayList<>();
        /** Body pose records by render state, for armour posed from the same state to share. */
        private final Map<Object, Integer> bodyPoses = new IdentityHashMap<>();
        private final List<PendingPose> pending = new ArrayList<>();
        private @Nullable MappableRingBuffer poses;
        private boolean solidDrawn, translucentDrawn;
    }

    /** Pose records shared by every player batch of a frame. */
    private static @Nullable MappableRingBuffer POSES;
    private static float[] poseData = new float[0];
    /** -Dlumen.crowd.verifyPoses=true: pose every shared armour piece itself too and compare bit for bit. */
    private static final boolean VERIFY_POSES = Boolean.getBoolean("lumen.crowd.verifyPoses");
    public static long sharedPosesLastFrame, ownPosesLastFrame, poseMismatchesTotal;

    private static final Map<BatchKey, MappableRingBuffer> BUFFERS = new HashMap<>();
    private static final Map<BatchKey, Scratch> SCRATCHES = new HashMap<>();
    private static final Map<PipelineKey, RenderPipeline> PIPELINES = new HashMap<>();
    private static final PoseStack SCRATCH = new PoseStack();
    private static @Nullable Frame preparing;
    public static long instancesLastFrame;
    public static boolean DEBUG_ONCE;

    public static boolean enabled() { return CrowdOptions.INSTANCING; }

    /** FeatureRenderDispatcher.prepareFrame start. */
    public static void beginPrepare() {
        preparing = enabled() ? new Frame() : null;
        if (preparing != null) ItemMesh.trim();
    }

    private static Batch batch(Frame frame, BatchKey key, Kind kind, InstanceMesh mesh, RenderType type, boolean atlas) {
        Batch batch = frame.batches.get(key);
        if (batch == null) {
            Scratch scratch = SCRATCHES.computeIfAbsent(key, k -> new Scratch());
            frame.batches.put(key, batch = new Batch(kind, mesh, type, key.pipeline(), atlas, scratch));
        }
        return batch;
    }

    private static boolean lumenPackDrawsEntities() {
        // A Lumen pack (or the shadow pass) draws entities with its own programs: leave those vanilla.
        return org.enyo.lumen.client.render.GeometryHooks.active(org.enyo.lumen.client.render.GeometryStage.ENTITY)
                || org.enyo.lumen.client.render.GeometryHooks.active(org.enyo.lumen.client.render.GeometryStage.ENTITY_TRANSLUCENT);
    }

    /**
     * Render thread, during feature preparation: a held or worn item (one baked quad list with
     * one pose). Instanced when its quads are plain cutout item geometry; returns false otherwise.
     */
    public static boolean tryAcceptItem(ItemFeatureRenderer.Submit submit) {
        Frame frame = preparing;
        if (frame == null || submit.outlineColor() != 0 || lumenPackDrawsEntities()) return false;
        // Crowds hold things; GUI icons and first-person items gain nothing and stay vanilla.
        var context = submit.displayContext();
        if (context != net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                && context != net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_LEFT_HAND) return false;
        ItemMesh mesh = ItemMesh.of(submit.quads(), submit.foilType());
        if (mesh == null) return false;
        Batch batch = batch(frame, new BatchKey(mesh.pipeline, mesh, mesh.renderType), Kind.ITEM, mesh, mesh.renderType, false);
        int at = batch.reserve(0f);
        mesh.write(submit.pose(), submit.lightCoords(), submit.overlayCoords(), submit.tintLayers(), batch.data, at);
        return true;
    }

    /**
     * Render thread, during feature preparation. Takes the submit if it can be instanced
     * (returns true, vanilla must then skip it), otherwise returns false and changes nothing.
     */
    public static boolean tryAccept(ModelFeatureRenderer.Submit<?> submit) {
        Frame frame = preparing;
        if (frame == null || submit.sheetedDecalPose() != null || submit.uvMapping() != null) return false;
        if (lumenPackDrawsEntities()) return false;
        Model<?> model = submit.model();
        if (model.getClass() != PlayerModel.class) return false;
        RenderType type = submit.renderType();
        CrowdRenderSetupAccess setup = (CrowdRenderSetupAccess) (Object) ((CrowdRenderTypeStateAccess) type).lumenCrowd$state();
        Kind kind = kindOf(setup.lumenCrowd$pipeline());
        if (kind == null) return false;
        if (kind == Kind.TRANSLUCENT && Minecraft.getInstance().gameRenderer.useImprovedTransparency()) return false;
        Map<String, ?> textures = setup.lumenCrowd$textures();
        if (!(textures.get("Sampler0") instanceof CrowdTextureBindingAccess binding)) return false;
        RenderPipeline vanillaPipeline = setup.lumenCrowd$pipeline();
        boolean armour = kind == Kind.ARMOUR;
        int slot = -1;
        if (armour) {
            // Trims are a coplanar decal (depth EQUAL) with a UV mapping, so they stay vanilla. The
            // armour under a trim must then stay vanilla too, or it would be drawn after its trim.
            if (hasTrim(submit.state())) return false;
        } else {
            if (textures.size() != 1) return false;
            AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(binding.lumenCrowd$location());
            GpuTexture gpu = texture.getTexture();
            if (gpu == null) return false;
            slot = SkinAtlas.slot(gpu);
            if (slot < 0) return false;
        }

        PlayerMesh mesh = PlayerMesh.of(model);
        if (mesh == null) return false;
        Batch batch = batch(frame, new BatchKey(vanillaPipeline, mesh, armour ? type : null), kind, mesh, type, !armour);
        int at = batch.reserve(submit.distanceToCameraSq());
        // Posing is deferred to finishPrepare: armour then shares its body's record whatever order the groups come in.
        PoseJob job = new PoseJob((PlayerModel) model, submit.state(), submit.pose(), mesh);
        if (armour) {
            frame.pending.add(new PendingPose(batch, at, job));
        } else {
            int index = frame.jobs.size();
            frame.jobs.add(job);
            frame.bodyPoses.putIfAbsent(submit.state(), index);
            batch.data[at + 3] = index;
        }
        float[] out = batch.data;
        // Shared textures are sampled directly: origin 0, scale 1.
        out[at] = armour ? 0f : SkinAtlas.u(slot);
        out[at + 1] = armour ? 0f : SkinAtlas.v(slot);
        out[at + 2] = armour ? 1f : SkinAtlas.scale();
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
        return true;
    }

    @SuppressWarnings("unchecked")
    private static void setupAnim(PlayerModel model, Object state) {
        ((Model<Object>) (Model<?>) model).setupAnim(state);
    }

    private static boolean samePose(PoseStack.Pose a, PoseStack.Pose b) {
        // JOML equals compares floatToIntBits: bit-exact.
        return a == b || a.pose().equals(b.pose()) && a.normal().equals(b.normal())
                && ((CrowdPoseAccess) (Object) a).lumenCrowd$trustedNormals() == ((CrowdPoseAccess) (Object) b).lumenCrowd$trustedNormals();
    }

    /**
     * Gives every pending armour instance a pose record: its body's when the body was posed from
     * the same render state under the same submit pose and the meshes share poses, its own otherwise.
     * Then computes all records into {@link #poseData}. Returns the number of records.
     */
    private static int resolvePoses(Frame frame) {
        long shared = 0;
        for (PendingPose p : frame.pending) {
            PoseJob own = p.own();
            Integer body = frame.bodyPoses.get(own.state());
            int index;
            if (body != null && samePose(frame.jobs.get(body).pose(), own.pose()) && own.mesh().sharesPoseWith(frame.jobs.get(body).mesh())) {
                index = body;
                shared++;
            } else {
                index = frame.jobs.size();
                frame.jobs.add(own);
            }
            p.batch().data[p.at() + 3] = index;
        }
        int count = frame.jobs.size();
        int floats = PlayerMesh.POSE_STRIDE * 4;
        if (poseData.length < count * floats) poseData = new float[Math.max(count * floats, poseData.length * 2)];
        float[] data = poseData;
        List<PoseJob> jobs = frame.jobs;
        PoseWorkers.run(count, (i, stack, onRenderThread) -> {
            PoseJob job = jobs.get(i);
            if (onRenderThread) {
                setupAnim(job.model(), job.state());
                job.mesh().writePose(job.pose(), data, i * floats, stack);
            } else {
                PoseWorkers.Copy copy = PoseWorkers.copyOf(job.model(), job.mesh());
                copy.syncFlags();
                setupAnim(copy.model(), job.state());
                PlayerMesh.writePose(job.pose(), data, i * floats, stack, copy.root(), copy.slots());
            }
        });
        if (VERIFY_POSES) {
            if (PoseWorkers.parallel(count)) verifySerial(frame, floats);
            verifyShared(frame, floats);
        }
        sharedPosesLastFrame = shared;
        ownPosesLastFrame = count;
        return count;
    }

    /** Recomputes every record on the render thread with the original models and compares bit for bit. */
    private static void verifySerial(Frame frame, int floats) {
        float[] own = new float[floats];
        long mismatches = 0;
        for (int i = 0; i < frame.jobs.size(); i++) {
            PoseJob job = frame.jobs.get(i);
            setupAnim(job.model(), job.state());
            job.mesh().writePose(job.pose(), own, 0, SCRATCH);
            for (int k = 0; k < floats; k++) {
                if (Float.floatToRawIntBits(own[k]) != Float.floatToRawIntBits(poseData[i * floats + k])) { mismatches++; break; }
            }
        }
        if (mismatches > 0) {
            poseMismatchesTotal += mismatches;
            org.slf4j.LoggerFactory.getLogger("lumen").warn("[lumen_players] {} parallel pose records differ from serial", mismatches);
        }
    }

    /** Poses each shared armour piece with its own model and compares it with the record it reads. */
    private static void verifyShared(Frame frame, int floats) {
        float[] own = new float[floats];
        long mismatches = 0;
        for (PendingPose p : frame.pending) {
            int index = (int) p.batch().data[p.at() + 3];
            PoseJob job = p.own();
            if (frame.jobs.get(index) == job) continue; // not shared
            setupAnim(job.model(), job.state());
            job.mesh().writePose(job.pose(), own, 0, SCRATCH);
            // Compare only the slots the armour mesh draws; the body's other slots are not read.
            outer:
            for (int s : job.mesh().drawnSlots()) {
                for (int i = s * PlayerMesh.PER_PART * 4, end = i + PlayerMesh.PER_PART * 4; i < end; i++) {
                    if (Float.floatToRawIntBits(own[i]) != Float.floatToRawIntBits(poseData[index * floats + i])) {
                        mismatches++;
                        break outer;
                    }
                }
            }
        }
        if (mismatches > 0) {
            poseMismatchesTotal += mismatches;
            org.slf4j.LoggerFactory.getLogger("lumen").warn("[lumen_players] {} shared armour poses differ from their own", mismatches);
        }
    }

    private static boolean hasTrim(Object state) {
        if (!(state instanceof HumanoidRenderState h)) return true;
        return h.headEquipment.has(DataComponents.TRIM) || h.chestEquipment.has(DataComponents.TRIM)
                || h.legsEquipment.has(DataComponents.TRIM) || h.feetEquipment.has(DataComponents.TRIM);
    }

    private static @Nullable Kind kindOf(RenderPipeline pipeline) {
        // 26.3 fuses armour glint into the armour draw (entity shader with GLINT), so both are plain draws.
        if (pipeline == RenderPipelines.ARMOR_CUTOUT_NO_CULL || pipeline == RenderPipelines.ARMOR_CUTOUT_NO_CULL_GLINT) return Kind.ARMOUR;
        if (pipeline == RenderPipelines.ENTITY_SOLID) return Kind.SOLID;
        if (pipeline == RenderPipelines.ENTITY_CUTOUT) return Kind.CUTOUT;
        if (pipeline == RenderPipelines.ENTITY_TRANSLUCENT) return Kind.TRANSLUCENT;
        return null;
    }

    /** End of preparation, outside any render pass: upload instance data and prepare render state. */
    public static @Nullable Frame finishPrepare() {
        Frame frame = preparing;
        preparing = null;
        // Several preparations run per frame (world, then passes with no players): only "disabled" resets the count.
        if (frame == null) { instancesLastFrame = 0; return null; }
        if (frame.batches.isEmpty()) return null;
        int poseCount = resolvePoses(frame);
        if (poseCount > 0) {
            int bytes = poseCount * PlayerMesh.POSE_STRIDE * 16;
            MappableRingBuffer ring = POSES;
            if (ring == null || ring.size() < bytes) {
                if (ring != null) ring.close();
                int size = Math.max(1 << 16, Integer.highestOneBit(Math.max(1, bytes - 1)) << 1);
                POSES = ring = new MappableRingBuffer(() -> "Lumen crowd player poses", 256 | 2, size);
            } else {
                ring.rotate();
            }
            try (GpuBufferSlice.MappedView view = ring.currentBuffer().slice(0L, bytes).map(false, true)) {
                view.data().order(ByteOrder.nativeOrder()).asFloatBuffer().put(poseData, 0, bytes / 4);
            }
            frame.poses = ring;
        }
        long total = 0;
        for (Map.Entry<BatchKey, Batch> entry : frame.batches.entrySet()) {
            Batch batch = entry.getValue();
            total += batch.count;
            int floats = batch.mesh.stride() * 4;
            Scratch scratch = batch.scratch;
            boolean sorted = batch.kind == Kind.TRANSLUCENT;
            if (sorted) {
                // Translucent instances are drawn back to front, like vanilla's distance-sorted submits.
                if (scratch.order.length < batch.count) scratch.order = new int[Math.max(64, batch.count * 2)];
                int[] order = scratch.order;
                for (int i = 0; i < batch.count; i++) order[i] = i;
                float[] d = scratch.distance;
                it.unimi.dsi.fastutil.ints.IntArrays.mergeSort(order, 0, batch.count, (a, b) -> {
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
                if (sorted) {
                    for (int i = 0; i < batch.count; i++) target.put(batch.data, scratch.order[i] * floats, floats);
                } else {
                    target.put(batch.data, 0, batch.count * floats);
                }
            }
            batch.buffer = ring;
            batch.prepared = batch.renderType.prepare();
            RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).getBuffer(batch.mesh.indexCount());
        }
        instancesLastFrame = total;
        if (DEBUG_ONCE) {
            DEBUG_ONCE = false;
            for (Map.Entry<BatchKey, Batch> e : frame.batches.entrySet()) {
                Batch b = e.getValue();
                float[] d = b.data;
                org.slf4j.LoggerFactory.getLogger("lumen").info("DEBUG batch {} {} stride={} count={} indexCount={} first={}",
                        b.kind, b.pipeline.getLocation(), b.mesh.stride(), b.count, b.mesh.indexCount(),
                        java.util.Arrays.toString(java.util.Arrays.copyOf(d, Math.min(d.length, 36))));
            }
        }
        return frame;
    }

    /** After the solid phase of a prepared frame. */
    public static void drawSolid(@Nullable Frame frame, RenderPass pass) {
        if (frame == null || frame.solidDrawn) return;
        frame.solidDrawn = true;
        for (Batch batch : frame.batches.values()) if (batch.kind != Kind.TRANSLUCENT) draw(frame, batch, pass);
    }

    /** With translucent models of a prepared frame. */
    public static void drawTranslucent(@Nullable Frame frame, RenderPass pass) {
        if (frame == null || frame.translucentDrawn) return;
        frame.translucentDrawn = true;
        for (Batch batch : frame.batches.values()) if (batch.kind == Kind.TRANSLUCENT) draw(frame, batch, pass);
    }

    /** True when the frame instanced any player body or armour (items alone don't count). */
    public static boolean hasPlayers(Frame frame) {
        return frame.poses != null;
    }

    /** Every batch of a frame, in its own pass (used for the name-tag player depth). */
    public static void drawAll(Frame frame, RenderPass pass) {
        for (Batch batch : frame.batches.values()) draw(frame, batch, pass);
    }

    private static void draw(Frame frame, Batch batch, RenderPass pass) {
        PreparedRenderType prepared = batch.prepared;
        if (prepared == null || batch.buffer == null || batch.count == 0) return;
        boolean poses = batch.mesh.usesPoses();
        if (poses && frame.poses == null) return;
        pass.pushDebugGroup(() -> "Lumen crowd instanced " + batch.kind);
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipelineFor(batch.pipeline, batch.mesh)));
        if (prepared.scissorState().enabled()) {
            pass.enableScissor(prepared.scissorState().x(), prepared.scissorState().y(), prepared.scissorState().width(), prepared.scissorState().height());
        }
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", prepared.dynamicTransforms());
        for (PreparedRenderType.Texture texture : prepared.textures()) {
            pass.setUniform(texture.name(), batch.atlas && "Sampler0".equals(texture.name()) ? SkinAtlas.view() : texture.textureView(), texture.sampler());
        }
        pass.setUniform("ActorbotInstances", batch.buffer.currentBuffer());
        if (poses) pass.setUniform("ActorbotPoses", frame.poses.currentBuffer());
        pass.setVertexBuffer(0, batch.mesh.vertices().slice());
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        pass.setIndexBuffer(indices.getBuffer(), indices.type());
        pass.drawIndexed(batch.mesh.indexCount(), batch.count, 0, 0, 0);
        pass.popDebugGroup();
    }

    /** The vanilla pipeline with only the vertex shader swapped and the instance buffer added. */
    private static RenderPipeline pipelineFor(RenderPipeline original, InstanceMesh mesh) {
        return PIPELINES.computeIfAbsent(new PipelineKey(original, mesh.vertexShader(), mesh.stride(), mesh.usesPoses()), key -> {
            RenderPipeline o = key.original();
            // Unique per key: some vanilla pipelines share a location (item_cutout and its glint variant).
            RenderPipeline.Builder builder = RenderPipeline.builder()
                    .withLocation(Identifier.fromNamespaceAndPath("lumen",
                            "crowd/instanced/" + o.getLocation().getPath().replace('/', '_') + "_" + PIPELINES.size()))
                    .withVertexShader(key.shader())
                    .withFragmentShader(o.getShaders().get(ShaderType.FRAGMENT))
                    .withPolygonMode(o.getPolygonMode())
                    .withCull(o.isCull())
                    .withShaderDefine("ACTORBOT_STRIDE", key.stride());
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
            if (key.poses()) {
                builder.withShaderDefine("ACTORBOT_POSE_STRIDE", PlayerMesh.POSE_STRIDE);
                builder.withBindGroupLayout(BindGroupLayout.builder().withUniform("ActorbotPoses", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT).build());
            }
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
