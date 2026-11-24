package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vertex.VertexFormat;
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
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.rendertype.RenderTypes;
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
    /** TRIM and TRIM_GLINT are layers over armour: drawn after every other solid batch, in that order, like vanilla's submit order. */
    enum Kind {
        SOLID, CUTOUT, ARMOUR, ITEM, TRANSLUCENT, TRIM, TRIM_GLINT,
        /** A held shield's base (solid, sprite-mapped), its banner pattern layers (translucent, ordered) and the glint over a patterned shield. */
        SHIELD, PATTERN, SHIELD_GLINT,
        /** The glint over an enchanted held item: Minecraft 26.2 draws it as a second (foil) pass over the item. */
        ITEM_GLINT;
        /** Instances drawn back to front within the batch. */
        boolean sorted() { return this == TRANSLUCENT || this == PATTERN; }
    }

    /**
     * Skins share one batch per pipeline and mesh through the atlas ({@code direct == null}).
     * Shared textures (armour) are bound as they are, one batch per render type.
     */
    private record BatchKey(RenderPipeline pipeline, InstanceMesh mesh, @Nullable RenderType direct, int layer) {}

    private record PipelineKey(RenderPipeline original, Identifier shader, int stride, boolean poses, boolean separateV, boolean entityFormat) {}

    /** One pose record to compute: a player model posed from a render state under a submit pose. */
    private record PoseJob(Model<?> model, Object state, PoseStack.Pose pose, PlayerMesh mesh) {}

    /** A non-player layer's mesh and exact pose (JOML equals and hashCode compare float bits). */
    private record LayerPose(PlayerMesh mesh, org.joml.Matrix4f pose, org.joml.Matrix3f normal, boolean trusted) {}

    /** An instance whose pose record is chosen at the end of preparation. */
    private record PendingPose(Batch batch, int at, PoseJob own) {}

    /** CPU-side instance arrays, kept per batch key across frames so they are not regrown each frame. */
    private static final class Scratch {
        float[] data = new float[0];
        float[] distance = new float[0];
        int[] order = new int[0];
    }

    private static final class Batch {
        int keyId;
        /** Banner pattern layer (0 for everything else). */
        int layer;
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
            if (kind.sorted()) {
                if (count >= scratch.distance.length) scratch.distance = java.util.Arrays.copyOf(scratch.distance, Math.max(64, scratch.distance.length * 2));
                scratch.distance[count] = distanceSq;
            }
            return count++ * floats;
        }

        /** Room for {@code instances} instances (data, and distances when translucent), keeping what is there. */
        void ensure(int instances) {
            int floats = mesh.stride() * 4;
            if (instances * floats > data.length) scratch.data = data = java.util.Arrays.copyOf(data, Math.max(instances * floats, data.length * 2));
            if (kind.sorted() && instances > scratch.distance.length)
                scratch.distance = java.util.Arrays.copyOf(scratch.distance, Math.max(instances, scratch.distance.length * 2));
        }
    }

    /** A batch key and what is needed to open its batch, numbered once so replays skip the hash lookup. */
    private record KeyInfo(BatchKey key, Kind kind, InstanceMesh mesh, RenderType type, boolean atlas) {}
    private static final List<KeyInfo> KEYS = new ArrayList<>();
    private static final Map<BatchKey, Integer> KEY_IDS = new HashMap<>();
    private static int keysGeneration;

    /**
     * A LOD bot's instances and pose records from its last update (see {@link CrowdLod}), stored
     * flat: entry i is {@code entryFloats[i]} floats at {@code entryOffset[i]} in {@code data}, for
     * batch key {@code entryKey[i]}, reading pose record {@code entryRecord[i]} (-1 for an item,
     * whose matrix is in the instance).
     */
    static final class Snapshot {
        CrowdLod.Marker marker;
        /** The render state of the last update when it had a name tag (drawn again on replayed frames), else null. */
        net.minecraft.client.renderer.entity.state.@Nullable EntityRenderState tagState;
        final Owner owner = new Owner(this);
        boolean valid;
        int frame, lastUsed, generation, epoch;
        /** Camera-relative position at the last update, and on the frame being replayed. */
        double capX, capY, capZ, nowX, nowY, nowZ;
        float[] records = new float[0];
        int recordCount;
        float[] data = new float[0];
        int[] entryKey = new int[8], entryOffset = new int[8], entryFloats = new int[8], entryRecord = new int[8];
        int entryCount;
        /** The record of the skin body drawn at full tint alpha, -1 if none: what occludes others. */
        int bodyRecord = -1;
        /** On a replayed frame: where its records start in the frame's pose table, and the move applied to them. */
        int replayBase;
        /** Slot index of each entry in its batch on the frame being replayed. */
        int[] replayAt = new int[8];
        float replayDx, replayDy, replayDz;

        boolean drawable() { return valid && generation == ItemMesh.generation; }
    }

    /** What a LOD bot submitted while being updated this frame. */
    static final class Owner {
        final Snapshot snapshot;
        int submitted;
        boolean foreign;
        double relX, relY, relZ;
        final ArrayList<Batch> batches = new ArrayList<>();
        final it.unimi.dsi.fastutil.ints.IntArrayList at = new it.unimi.dsi.fastutil.ints.IntArrayList();

        Owner(Snapshot snapshot) { this.snapshot = snapshot; }

        Owner reset() {
            submitted = 0;
            foreign = false;
            batches.clear();
            at.clear();
            return this;
        }

        void note(Batch batch, int offset) { batches.add(batch); at.add(offset); }
    }

    /** One prepared frame's batches; drawn by that frame's execute calls. */
    public static final class Frame {
        // Insertion order follows vanilla's submit order, so coplanar layers (dyed leather base,
        // then overlay) are drawn in the same order and the later one wins the LEQUAL depth tie.
        private final Map<BatchKey, Batch> batches = new java.util.LinkedHashMap<>();
        /** The same batches by key id (see {@link #KEYS}). */
        private Batch[] byId = new Batch[16];
        private final List<PoseJob> jobs = new ArrayList<>(jobsHint);
        /** Body pose records by render state, for armour posed from the same state to share. */
        private final Map<Object, Integer> bodyPoses = new IdentityHashMap<>(jobsHint);
        private final List<PendingPose> pending = new ArrayList<>(pendingHint);
        /** Records of shield layers by model and exact pose (see resolvePoses). */
        private final Map<LayerPose, Integer> layerPoses = new HashMap<>();
        private @Nullable MappableRingBuffer poses;
        private boolean solidDrawn, translucentDrawn;
    }

    /** Last frame's list sizes, so a frame's lists don't regrow from empty. */
    private static int jobsHint = 16, pendingHint = 16;

    /** Pose records shared by every player batch of a frame. */
    private static @Nullable MappableRingBuffer POSES;
    private static float[] poseData = new float[0];
    /** -Dlumen.crowd.verifyPoses=true: pose every shared armour piece itself too and compare bit for bit. */
    private static final boolean VERIFY_POSES = Boolean.getBoolean("lumen.crowd.verifyPoses");
    /** -Dlumen.crowd.disableItems=true: held items stay vanilla (diagnostics). */
    private static final boolean NO_ITEMS = Boolean.getBoolean("lumen.crowd.disableItems");
    public static long sharedPosesLastFrame, ownPosesLastFrame, poseMismatchesTotal;

    private static final Map<BatchKey, MappableRingBuffer> BUFFERS = new HashMap<>();
    private static final Map<BatchKey, Scratch> SCRATCHES = new HashMap<>();
    private static final Map<PipelineKey, Variants> PIPELINES = new HashMap<>();
    private static final PoseStack SCRATCH = new PoseStack();
    private static @Nullable Frame preparing;
    public static long instancesLastFrame;
    public static boolean DEBUG_ONCE;

    /** The glint vanilla draws over enchanted armour, a separate draw of the piece after it (one shared render type). */
    private static final RenderType TRIMMED_GLINT = RenderTypes.armorEntityGlint();
    /** The glint over a cutout held item (ItemFeatureRenderer.getFoilBuffer: not translucent). */
    private static final RenderType ITEM_GLINT_TYPE = RenderTypes.glint();
    /** -Dlumen.crowd.disableItemGlint=true: enchanted held items stay vanilla. */
    private static final boolean ITEM_GLINT = !Boolean.getBoolean("lumen.crowd.disableItemGlint");

    public static boolean enabled() { return CrowdOptions.INSTANCING && !unusable; }
    /** Set if an instanced pipeline can't be compiled even from built-in shaders (see draw). */
    private static boolean unusable;

    /** Set while LevelRenderer.render runs: only the world's preparation is instanced (see CrowdLevelRenderMixin). */
    public static boolean inLevelRender;

    /** FeatureRenderDispatcher.prepareFrame start. */
    public static void beginPrepare() {
        // A few players stay on vanilla's path; instancing only starts with a crowd in view.
        preparing = enabled() && inLevelRender && CrowdLod.instancing() ? new Frame() : null;
        if (preparing != null) {
            ItemMesh.trim();
            // Item meshes were freed: their batch keys go too (snapshots from before are no longer drawable).
            if (keysGeneration != ItemMesh.generation) { KEYS.clear(); KEY_IDS.clear(); keysGeneration = ItemMesh.generation; }
        }
    }

    private static Batch batch(Frame frame, BatchKey key, Kind kind, InstanceMesh mesh, RenderType type, boolean atlas) {
        Batch batch = frame.batches.get(key);
        if (batch == null) {
            Scratch scratch = SCRATCHES.computeIfAbsent(key, k -> new Scratch());
            frame.batches.put(key, batch = new Batch(kind, mesh, type, key.pipeline(), atlas, scratch));
            batch.layer = key.layer();
            Integer id = KEY_IDS.get(key);
            if (id == null) {
                id = KEYS.size();
                KEYS.add(new KeyInfo(key, kind, mesh, type, atlas));
                KEY_IDS.put(key, id);
            }
            batch.keyId = id;
            if (frame.byId.length <= id) frame.byId = java.util.Arrays.copyOf(frame.byId, Math.max(id + 1, frame.byId.length * 2));
            frame.byId[id] = batch;
        }
        return batch;
    }

    private static Batch batchById(Frame frame, int id) {
        Batch batch = id < frame.byId.length ? frame.byId[id] : null;
        if (batch != null) return batch;
        KeyInfo info = KEYS.get(id);
        return batch(frame, info.key(), info.kind(), info.mesh(), info.type(), info.atlas());
    }

    static boolean lumenPackDrawsEntities() {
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
        if (NO_ITEMS || frame == null || submit.outlineColor() != 0 || lumenPackDrawsEntities()) return false;
        // Crowds hold things; GUI icons and first-person items gain nothing and stay vanilla.
        var context = submit.displayContext();
        if (context != net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                && context != net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_LEFT_HAND) return false;
        // Standard foil: the item itself, plus the glint vanilla draws over it in a second pass with the
        // same vertices (a special foil uses a decal pose and stays vanilla).
        var foil = submit.foilType();
        boolean glint = foil == net.minecraft.client.renderer.item.ItemStackRenderState.FoilType.STANDARD;
        if (glint && !ITEM_GLINT) return false;
        ItemMesh mesh = ItemMesh.of(submit.quads(), glint ? net.minecraft.client.renderer.item.ItemStackRenderState.FoilType.NONE : foil);
        if (mesh == null) return false;
        Owner owner = CrowdLod.ownerOfItem(submit);
        Batch batch = batch(frame, new BatchKey(mesh.pipeline, mesh, mesh.renderType, 0), Kind.ITEM, mesh, mesh.renderType, false);
        int at = batch.reserve(0f);
        mesh.write(submit.pose(), submit.lightCoords(), submit.overlayCoords(), submit.tintLayers(), batch.data, at);
        if (owner != null) owner.note(batch, at);
        if (glint) {
            Batch g = batch(frame, new BatchKey(RenderPipelines.GLINT, mesh, ITEM_GLINT_TYPE, 0), Kind.ITEM_GLINT, mesh, ITEM_GLINT_TYPE, false);
            int gat = g.reserve(0f);
            mesh.write(submit.pose(), submit.lightCoords(), submit.overlayCoords(), submit.tintLayers(), g.data, gat);
            // One vanilla submit, two batches: the snapshot must count both to stay replayable.
            if (owner != null) { owner.note(g, gat); owner.submitted++; }
        }
        return true;
    }

    /**
     * Render thread, during feature preparation. Takes the submit if it can be instanced
     * (returns true, vanilla must then skip it), otherwise returns false and changes nothing.
     */
    public static boolean tryAccept(ModelFeatureRenderer.Submit<?> submit) {
        Frame frame = preparing;
        if (frame == null || submit.sheetedDecalPose() != null) return false;
        if (lumenPackDrawsEntities()) return false;
        Model<?> model = submit.model();
        // A player body, its armour, its cape (PlayerCapeModel: the player skeleton plus body/cape),
        // or a held shield (ShieldModel: plate and handle, with its banner pattern layers and glint).
        Class<?> modelClass = model.getClass();
        boolean cape = modelClass == net.minecraft.client.model.player.PlayerCapeModel.class;
        boolean shield = modelClass == net.minecraft.client.model.object.equipment.ShieldModel.class;
        if (modelClass != PlayerModel.class && !cape && !shield) return false;
        if (cape && !CrowdOptions.CAPES || shield && !CrowdOptions.SHIELDS) return false;
        // Only shields a player entity submitted in the world: never GUI icons or the first-person hand.
        if (shield && !CrowdLod.isPlayerShield(submit)) return false;
        RenderType type = submit.renderType();
        CrowdRenderSetupAccess setup = (CrowdRenderSetupAccess) (Object) ((CrowdRenderTypeStateAccess) type).lumenCrowd$state();
        RenderPipeline vanillaPipeline = setup.lumenCrowd$pipeline();
        TextureAtlasSprite mapping = submit.sprite();
        Kind kind;
        if (shield) {
            // Every shield layer samples a sprite: the base (solid, or solid with fused glint), each
            // banner pattern layer (translucent, in order), and the glint over a patterned shield.
            if (mapping == null) return false;
            if (vanillaPipeline == RenderPipelines.ENTITY_SOLID) kind = Kind.SHIELD;
            else if (vanillaPipeline == RenderPipelines.BANNER_PATTERN) kind = Kind.PATTERN;
            else if (vanillaPipeline == RenderPipelines.GLINT) kind = Kind.SHIELD_GLINT;
            else return false;
        } else if (mapping != null) {
            // An armour trim: the piece's model again, on the trim's paletted texture through a sprite
            // mapping, with the armour pipeline (or its depth-EQUAL decal variant for decal patterns).
            if (vanillaPipeline != RenderPipelines.ARMOR_CUTOUT_NO_CULL && vanillaPipeline != RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL) return false;
            kind = Kind.TRIM;
        } else if (type == TRIMMED_GLINT) {
            kind = Kind.TRIM_GLINT; // the glint vanilla draws over enchanted trimmed armour, after its trim
        } else {
            kind = kindOf(vanillaPipeline);
        }
        if (kind == null) return false;
        // 26.2 uses the trimmed-armour glint for every enchanted piece, trimmed or not: it follows its armour's rule.
        if (!CrowdOptions.TRIMS && (kind == Kind.TRIM || (kind == Kind.TRIM_GLINT || kind == Kind.ARMOUR) && hasTrim(submit.state()))) return false;
        Map<String, ?> textures = setup.lumenCrowd$textures();
        if (!(textures.get("Sampler0") instanceof CrowdTextureBindingAccess binding)) return false;
        // Armour, capes and shields bind their own textures; bodies sample the skin atlas.
        // A cape texture is 64x32, not a skin, so it is bound as it is (and posed as its own record).
        boolean armour = kind == Kind.ARMOUR || kind == Kind.TRIM || kind == Kind.TRIM_GLINT || cape || shield;
        float u0 = 0f, v0 = 0f, su = 1f, sv = 1f;
        if (mapping != null) {
            u0 = mapping.getU(0f); su = mapping.getU(1f) - u0;
            v0 = mapping.getV(0f); sv = mapping.getV(1f) - v0;
            // Only an affine mapping (a sprite's min + span * uv) can be done per instance.
            if (Math.abs(mapping.getU(.5f) - (u0 + .5f * su)) > 1e-6f || Math.abs(mapping.getV(.5f) - (v0 + .5f * sv)) > 1e-6f) return false;
        }
        int slot = -1;
        if (!armour) {
            if (textures.size() != 1) return false;
            AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(binding.lumenCrowd$location());
            GpuTexture gpu = texture.getTexture();
            if (gpu == null) return false;
            slot = SkinAtlas.slot(gpu);
            if (slot < 0) return false;
        }

        PlayerMesh mesh = PlayerMesh.of(model);
        if (mesh == null) return false;
        InstanceMesh drawn = switch (kind) {
            case TRIM, SHIELD, PATTERN -> mesh.layer(LayerMesh.Type.TRIM);
            case TRIM_GLINT -> mesh.layer(LayerMesh.Type.GLINT);
            case SHIELD_GLINT -> mesh.layer(LayerMesh.Type.MAPPED_GLINT);
            default -> mesh;
        };
        // Banner pattern layers blend in order: one batch per layer, drawn layer by layer (vanilla draws them in increasing order groups).
        int layer = kind == Kind.PATTERN ? CrowdLod.patternLayer(submit) : 0;
        Batch batch = batch(frame, new BatchKey(vanillaPipeline, drawn, armour ? type : null, layer), kind, drawn, type, !armour);
        int at = batch.reserve(submit.distanceToCameraSq());
        Owner owner = CrowdLod.ownerOfModel(submit);
        if (owner != null) owner.note(batch, at);
        // Posing is deferred to finishPrepare: armour then shares its body's record whatever order the groups come in.
        PoseJob job = new PoseJob(model, submit.state(), submit.pose(), mesh);
        if (armour) {
            frame.pending.add(new PendingPose(batch, at, job));
        } else {
            int index = frame.jobs.size();
            frame.jobs.add(job);
            frame.bodyPoses.putIfAbsent(submit.state(), index);
            batch.data[at + 3] = index;
        }
        float[] out = batch.data;
        // Shared textures are sampled directly (origin 0, scale 1); a trim through its sprite mapping.
        out[at] = armour ? u0 : SkinAtlas.u(slot);
        out[at + 1] = armour ? v0 : SkinAtlas.v(slot);
        out[at + 2] = armour ? su : SkinAtlas.scale();
        if (drawn.separateVScale()) out[at + 12] = sv;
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
    private static void setupAnim(Model<?> model, Object state) {
        ((Model<Object>) model).setupAnim(state);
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
            int index;
            if (!(own.state() instanceof net.minecraft.client.renderer.entity.state.EntityRenderState)) {
                // A shield layer (state Unit, shared by every shield): its layers share one record when
                // posed by the same model under a bit-identical pose, as they are within one shield.
                LayerPose key = new LayerPose(own.mesh(), own.pose().pose(), own.pose().normal(), ((CrowdPoseAccess) (Object) own.pose()).lumenCrowd$trustedNormals());
                Integer first = frame.layerPoses.get(key);
                if (first != null) { index = first; shared++; }
                else { index = frame.jobs.size(); frame.jobs.add(own); frame.layerPoses.put(key, index); }
                p.batch().data[p.at() + 3] = index;
                continue;
            }
            Integer body = frame.bodyPoses.get(own.state());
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
        jobsHint = Math.max(16, count);
        pendingHint = Math.max(16, frame.pending.size());
        return count;
    }

    /** Snapshots replayed this frame, in pose-table order (see captureAndReplay). */
    private static final List<Snapshot> REPLAYED = new ArrayList<>();
    private static int[] recordScratch = new int[8];
    /** Per batch key: the next free slot while replays are being placed, -1 if untouched. */
    private static int[] replayCursor = new int[64];
    /** Instance upload scratch (render thread only, reused every frame). */
    private static final int UPLOAD_CHUNK = 1024;
    private static final List<Batch> UPLOADS = new ArrayList<>();
    private static final List<GpuBufferSlice.MappedView> VIEWS = new ArrayList<>();
    private static final List<FloatBuffer> TARGETS = new ArrayList<>();
    private static final it.unimi.dsi.fastutil.ints.IntArrayList CHUNK_BATCH = new it.unimi.dsi.fastutil.ints.IntArrayList(), CHUNK_FROM = new it.unimi.dsi.fastutil.ints.IntArrayList();
    /** Time spent in captureAndReplay, for the benchmark. */
    public static long lodNanos, lodFrames;

    /**
     * Crowd LOD, after this frame's own pose records are computed: stores what each LOD bot updated
     * this frame contributed (instances and the pose records they read), then appends the stored
     * contributions of the bots replayed this frame, moved by how far each bot moved relative to the
     * camera since its update. Pose matrices are camera-relative with no view rotation (that is in
     * ModelViewMat), so the move is a translation. Returns the new pose record count.
     */
    private static int captureAndReplay(Frame frame, int poseCount) {
        int pf = PlayerMesh.POSE_STRIDE * 4;
        for (Owner owner : CrowdLod.OWNERS.values()) {
            Snapshot s = owner.snapshot;
            int n = owner.batches.size();
            s.valid = n > 0 && n == owner.submitted && !owner.foreign;
            if (!s.valid) { if (CrowdDiagnostics.on) CrowdDiagnostics.invalidSnapshot(); continue; }
            s.frame = CrowdLod.frame;
            s.generation = ItemMesh.generation;
            s.capX = owner.relX; s.capY = owner.relY; s.capZ = owner.relZ;
            s.recordCount = 0;
            s.bodyRecord = -1;
            if (s.entryKey.length < n) {
                int size = Math.max(n, s.entryKey.length * 2);
                s.entryKey = new int[size]; s.entryOffset = new int[size]; s.entryFloats = new int[size]; s.entryRecord = new int[size];
            }
            s.entryCount = n;
            int length = 0;
            for (int i = 0; i < n; i++) length += owner.batches.get(i).mesh.stride() * 4;
            if (s.data.length < length) s.data = new float[length];
            int offset = 0;
            for (int i = 0; i < n; i++) {
                Batch b = owner.batches.get(i);
                int at = owner.at.getInt(i);
                int floats = b.mesh.stride() * 4;
                System.arraycopy(b.data, at, s.data, offset, floats);
                s.entryKey[i] = b.keyId;
                s.entryOffset[i] = offset;
                s.entryFloats[i] = floats;
                offset += floats;
                int record = -1;
                if (b.mesh.usesPoses()) {
                    int global = (int) b.data[at + 3];
                    for (int k = 0; k < s.recordCount; k++) if (recordScratch[k] == global) { record = k; break; }
                    if (record < 0) {
                        record = s.recordCount++;
                        if (recordScratch.length < s.recordCount) recordScratch = java.util.Arrays.copyOf(recordScratch, s.recordCount * 2);
                        recordScratch[record] = global;
                        if (s.records.length < s.recordCount * pf) s.records = java.util.Arrays.copyOf(s.records, s.recordCount * pf);
                        System.arraycopy(poseData, global * pf, s.records, record * pf, pf);
                    }
                }
                s.entryRecord[i] = record;
                // The skin body occludes: player bodies use entityTranslucent, but skin base layers are opaque
                // (vanilla forces their alpha when it loads a skin), so it counts at full tint alpha.
                if (record >= 0 && s.bodyRecord < 0 && b.atlas && b.kind != Kind.ARMOUR && b.kind != Kind.ITEM && b.data[at + 11] == 1f) s.bodyRecord = record;
            }
        }
        List<Snapshot> replays = CrowdLod.REPLAYS;
        REPLAYED.clear();
        if (replays.isEmpty()) return poseCount;
        int base = poseCount;
        // Pass 1 (serial, cheap): give every replayed piece its slot, in the same order as before,
        // counting per batch key in a compact array instead of touching each batch per piece.
        int keys = KEYS.size();
        if (replayCursor.length < keys) replayCursor = new int[Math.max(keys, replayCursor.length * 2)];
        int[] cursor = replayCursor;
        java.util.Arrays.fill(cursor, 0, keys, -1);
        for (int r = 0, size = replays.size(); r < size; r++) {
            Snapshot s = replays.get(r);
            // A stale snapshot (item meshes freed since) is skipped; the bot is updated next frame.
            if (!s.drawable()) continue;
            // Its records go straight from the snapshot into the mapped pose buffer (writeReplayedRecords).
            s.replayBase = base;
            s.replayDx = (float) (s.nowX - s.capX); s.replayDy = (float) (s.nowY - s.capY); s.replayDz = (float) (s.nowZ - s.capZ);
            REPLAYED.add(s);
            int n = s.entryCount;
            if (s.replayAt.length < n) s.replayAt = new int[s.entryKey.length];
            for (int i = 0; i < n; i++) {
                int k = s.entryKey[i];
                if (cursor[k] < 0) cursor[k] = batchById(frame, k).count;
                s.replayAt[i] = cursor[k]++;
            }
            base += s.recordCount;
        }
        // Each touched batch grows once to its final size.
        for (int k = 0; k < keys; k++) {
            if (cursor[k] < 0) continue;
            Batch b = frame.byId[k];
            b.ensure(cursor[k]);
            b.count = cursor[k];
        }
        // Pass 2 (all cores): copy each bot's pieces into its own slots. Slots never overlap, and
        // every value is computed exactly as before, so the batches hold the same bits.
        List<Snapshot> replayed = REPLAYED;
        Batch[] byId = frame.byId;
        int total = replayed.size();
        PoseWorkers.splitRange(total, (from, to) -> {
            for (int r = from; r < to; r++) {
                Snapshot s = replayed.get(r);
                float dx = s.replayDx, dy = s.replayDy, dz = s.replayDz;
                float distanceSq = (float) (s.nowX * s.nowX + s.nowY * s.nowY + s.nowZ * s.nowZ);
                float[] data = s.data;
                for (int i = 0, n = s.entryCount; i < n; i++) {
                    Batch b = byId[s.entryKey[i]];
                    int index = s.replayAt[i], floats = s.entryFloats[i], at = index * floats;
                    float[] out = b.data;
                    System.arraycopy(data, s.entryOffset[i], out, at, floats);
                    if (b.kind.sorted()) b.scratch.distance[index] = distanceSq;
                    int record = s.entryRecord[i];
                    if (record >= 0) {
                        out[at + 3] = s.replayBase + record;
                    } else {
                        out[at + 3] += dx; out[at + 7] += dy; out[at + 11] += dz;
                    }
                }
            }
        });
        return base;
    }

    /**
     * The records of the bots replayed this frame, straight from their snapshots into the mapped
     * pose table, each moved by its replay offset. Row r of each part's model matrix keeps its
     * translation in .w; the same float additions as on the CPU array, so the same bits.
     */
    private static void writeReplayedRecords(FloatBuffer target) {
        int pf = PlayerMesh.POSE_STRIDE * 4, step = PlayerMesh.PER_PART * 4;
        // Each bot writes only its own records (absolute puts leave the buffer position alone), so the bots are split across cores.
        List<Snapshot> replayed = REPLAYED;
        PoseWorkers.splitRange(replayed.size(), (from, to) -> {
            for (int r = from; r < to; r++) {
                Snapshot s = replayed.get(r);
                int start = s.replayBase * pf, floats = s.recordCount * pf;
                float[] rec = s.records;
                float dx = s.replayDx, dy = s.replayDy, dz = s.replayDz;
                target.put(start, rec, 0, floats);
                for (int t = 3; t < floats; t += step) {
                    target.put(start + t, rec[t] + dx);
                    target.put(start + t + 4, rec[t + 4] + dy);
                    target.put(start + t + 8, rec[t + 8] + dz);
                }
            }
        });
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

    /** With trim instancing off: armour under a vanilla trim must stay vanilla too, or it would be drawn after its trim. */
    private static boolean hasTrim(Object state) {
        if (!(state instanceof HumanoidRenderState h)) return true;
        return h.headEquipment.has(DataComponents.TRIM) || h.chestEquipment.has(DataComponents.TRIM)
                || h.legsEquipment.has(DataComponents.TRIM) || h.feetEquipment.has(DataComponents.TRIM);
    }

    private static @Nullable Kind kindOf(RenderPipeline pipeline) {
        // 26.2 draws armour glint as a separate submit after the piece (TRIMMED_GLINT, see tryAccept).
        if (pipeline == RenderPipelines.ARMOR_CUTOUT_NO_CULL) return Kind.ARMOUR;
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
        if (frame == null) { if (!enabled() || !CrowdLod.instancing()) instancesLastFrame = 0; CrowdLod.endPrepare(); return null; }
        if (frame.batches.isEmpty() && CrowdLod.REPLAYS.isEmpty()) { CrowdLod.endPrepare(); return null; }
        int ownPoses = resolvePoses(frame);
        long lodStart = System.nanoTime();
        int poseCount = captureAndReplay(frame, ownPoses);
        lodNanos += System.nanoTime() - lodStart;
        CrowdLod.endPrepare();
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
                FloatBuffer target = view.data().order(ByteOrder.nativeOrder()).asFloatBuffer();
                target.put(poseData, 0, ownPoses * PlayerMesh.POSE_STRIDE * 4);
                long replayStart = System.nanoTime();
                writeReplayedRecords(target);
                lodNanos += System.nanoTime() - replayStart;
            }
            frame.poses = ring;
        }
        REPLAYED.clear();
        lodFrames++;
        long total = 0;
        // Map every batch's buffer here (mapping stays on the render thread), fill them on all
        // cores in chunks (absolute writes to disjoint ranges), then unmap here again.
        List<Batch> uploads = UPLOADS;
        List<GpuBufferSlice.MappedView> views = VIEWS;
        List<FloatBuffer> targets = TARGETS;
        uploads.clear(); views.clear(); targets.clear();
        for (Map.Entry<BatchKey, Batch> entry : frame.batches.entrySet()) {
            Batch batch = entry.getValue();
            total += batch.count;
            int floats = batch.mesh.stride() * 4;
            Scratch scratch = batch.scratch;
            if (batch.kind.sorted()) {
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
            batch.buffer = ring;
            if (batch.count > 0) {
                GpuBufferSlice.MappedView view = ring.currentBuffer().slice(0L, bytes).map(false, true);
                views.add(view);
                targets.add(view.data().order(ByteOrder.nativeOrder()).asFloatBuffer());
                uploads.add(batch);
            }
        }
        try {
            // Chunks of up to UPLOAD_CHUNK instances across all batches.
            CHUNK_BATCH.clear(); CHUNK_FROM.clear();
            for (int u = 0; u < uploads.size(); u++) {
                for (int from = 0, n = uploads.get(u).count; from < n; from += UPLOAD_CHUNK) { CHUNK_BATCH.add(u); CHUNK_FROM.add(from); }
            }
            PoseWorkers.splitRange(CHUNK_BATCH.size(), (c0, c1) -> {
                for (int c = c0; c < c1; c++) {
                    int u = CHUNK_BATCH.getInt(c), from = CHUNK_FROM.getInt(c);
                    Batch batch = uploads.get(u);
                    FloatBuffer target = targets.get(u);
                    int floats = batch.mesh.stride() * 4, to = Math.min(batch.count, from + UPLOAD_CHUNK);
                    if (batch.kind.sorted()) {
                        int[] order = batch.scratch.order;
                        for (int i = from; i < to; i++) target.put(i * floats, batch.data, order[i] * floats, floats);
                    } else {
                        target.put(from * floats, batch.data, from * floats, (to - from) * floats);
                    }
                }
            });
        } finally {
            for (GpuBufferSlice.MappedView view : views) view.close();
            views.clear(); targets.clear(); uploads.clear();
        }
        for (Batch batch : frame.batches.values()) {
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
    public static void drawSolid(@Nullable Frame frame) {
        if (frame == null || frame.solidDrawn) return;
        frame.solidDrawn = true;
        try (Passes pass = new Passes()) {
        for (Batch batch : frame.batches.values()) {
            Kind k = batch.kind;
            if (k != Kind.TRANSLUCENT && k != Kind.TRIM && k != Kind.TRIM_GLINT && k != Kind.PATTERN && k != Kind.SHIELD_GLINT && k != Kind.ITEM_GLINT) draw(frame, batch, pass);
        }
        for (Batch batch : frame.batches.values()) if (batch.kind == Kind.TRIM) draw(frame, batch, pass);
        for (Batch batch : frame.batches.values()) if (batch.kind == Kind.TRIM_GLINT) draw(frame, batch, pass);
        // Item glint: vanilla prepares every item of a group, then every item's foil pass.
        for (Batch batch : frame.batches.values()) if (batch.kind == Kind.ITEM_GLINT) draw(frame, batch, pass);
        }
    }

    /** With translucent models of a prepared frame. */
    public static void drawTranslucent(@Nullable Frame frame) {
        if (frame == null || frame.translucentDrawn) return;
        frame.translucentDrawn = true;
        try (Passes pass = new Passes()) {
        for (Batch batch : frame.batches.values()) if (batch.kind == Kind.TRANSLUCENT) draw(frame, batch, pass);
        // Shield banner patterns, layer by layer (each layer blends over the ones below), then the glint
        // over patterned shields, which vanilla submits in the order group after the last layer.
        int top = -1;
        for (Batch batch : frame.batches.values()) if (batch.kind == Kind.PATTERN) top = Math.max(top, batch.layer);
        for (int layer = 0; layer <= top; layer++) {
            for (Batch batch : frame.batches.values()) if (batch.kind == Kind.PATTERN && batch.layer == layer) draw(frame, batch, pass);
        }
        for (Batch batch : frame.batches.values()) if (batch.kind == Kind.SHIELD_GLINT) draw(frame, batch, pass);
        }
    }

    /**
     * Minecraft 26.2 opens a render pass for every draw (PreparedRenderType.drawFromBuffer), on the
     * render type's output target unless RenderSystem overrides it. The crowd's batches open one the
     * same way and share it while consecutive batches draw to the same attachments.
     */
    private static final class Passes implements AutoCloseable {
        private final @Nullable RenderPass fixed;
        private @Nullable RenderPass pass;
        private @Nullable GpuTextureView color, depth;

        Passes() { this.fixed = null; }
        /** Every batch into one given pass (the name-tag player depth). */
        Passes(RenderPass fixed) { this.fixed = fixed; }

        /** Null when there is no depth to draw into: crowd pipelines always depth-test, so such batches are skipped. */
        @Nullable RenderPass forTarget(PreparedRenderType prepared) {
            if (fixed != null) return fixed;
            RenderTarget target = prepared.outputTarget().getRenderTarget();
            GpuTextureView c = RenderSystem.outputColorTextureOverride != null ? RenderSystem.outputColorTextureOverride : target.getColorTextureView();
            GpuTextureView d = RenderSystem.outputDepthTextureOverride != null ? RenderSystem.outputDepthTextureOverride
                    : target.useDepth ? target.getDepthTextureView() : null;
            if (d == null) return null;
            if (pass != null && c == color && d == depth) return pass;
            close();
            color = c;
            depth = d;
            return pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Lumen crowd instanced", c,
                    java.util.Optional.empty(), d, java.util.OptionalDouble.empty());
        }

        @Override public void close() {
            if (pass != null) pass.close();
            pass = null;
        }
    }

    /** True when the frame instanced any player body or armour (items alone don't count). */
    public static boolean hasPlayers(Frame frame) {
        return frame.poses != null;
    }

    /** Every batch of a frame, in its own pass (used for the name-tag player depth). */
    public static void drawAll(Frame frame, RenderPass target) {
        Passes pass = new Passes(target);
        // Glint writes no depth and only adds colour: nothing to contribute here.
        for (Batch batch : frame.batches.values()) if (batch.kind != Kind.TRIM_GLINT && batch.kind != Kind.SHIELD_GLINT && batch.kind != Kind.ITEM_GLINT && batch.kind != Kind.PATTERN) draw(frame, batch, pass);
    }

    private static void draw(Frame frame, Batch batch, Passes passes) {
        PreparedRenderType prepared = batch.prepared;
        if (prepared == null || batch.buffer == null || batch.count == 0) return;
        boolean poses = batch.mesh.usesPoses();
        if (poses && frame.poses == null) return;
        // A core-shader resource pack's own vertex shader when it replaced vanilla's, else Lumen's
        // (built-in shaders if the pack's fragment shader doesn't fit). See PackProofPipelines.
        Variants variants = pipelineFor(batch.pipeline, batch.mesh);
        var compiled = org.enyo.lumen.client.render.PackProofPipelines.get(variants.standard(), variants.adapted());
        if (compiled == null) {
            // Can't happen with Lumen's own shaders; if it does, stop instancing rather than crash.
            unusable = true;
            return;
        }
        RenderPass pass = passes.forTarget(prepared);
        if (pass == null) return;
        pass.pushDebugGroup(() -> "Lumen crowd instanced " + batch.kind);
        pass.setPipeline(compiled);
        if (prepared.scissorState().enabled()) {
            pass.enableScissor(prepared.scissorState().x(), prepared.scissorState().y(), prepared.scissorState().width(), prepared.scissorState().height());
        } else {
            pass.disableScissor();
        }
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", prepared.dynamicTransforms());
        for (PreparedRenderType.Texture texture : prepared.textures()) {
            pass.bindTexture(texture.name(), batch.atlas && "Sampler0".equals(texture.name()) ? SkinAtlas.view() : texture.textureView(), texture.sampler());
        }
        pass.setUniform("ActorbotInstances", batch.buffer.currentBuffer());
        if (poses) pass.setUniform("ActorbotPoses", frame.poses.currentBuffer());
        pass.setVertexBuffer(0, batch.mesh.vertices().slice());
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        pass.setIndexBuffer(indices.getBuffer(batch.mesh.indexCount()), indices.type());
        pass.drawIndexed(batch.mesh.indexCount(), batch.count, 0, 0, 0);
        pass.popDebugGroup();
    }

    /**
     * A crowd pipeline: Lumen's vertex shader, and its twin built from the resource pack's own
     * vertex shader (used when a pack replaced the vanilla one; see CrowdShaderInputs).
     */
    private record Variants(RenderPipeline standard, org.enyo.lumen.client.render.PackProofPipelines.@Nullable Adapted adapted) {}

    private static Variants pipelineFor(RenderPipeline original, InstanceMesh mesh) {
        return PIPELINES.computeIfAbsent(new PipelineKey(original, mesh.vertexShader(), mesh.stride(), mesh.usesPoses(), mesh.separateVScale(), mesh.keepsEntityVertexFormat()), key -> {
            // Unique per key: some vanilla pipelines share a location (item_cutout and its glint variant).
            String name = key.original().getLocation().getPath().replace('/', '_') + "_" + PIPELINES.size();
            RenderPipeline standard = buildPipeline(key, Identifier.fromNamespaceAndPath("lumen", "crowd/instanced/" + name), key.shader());
            org.enyo.lumen.client.render.PackProofPipelines.Adapted adapted = null;
            // A pack's glint.vsh reads raw UVs: posed glint layers take the glint inputs, not the skin-atlas ones.
            String inputs = CrowdShaderInputs.forShader(key.original() == RenderPipelines.GLINT && key.poses() ? LayerMesh.GLINT_SHADER : key.shader());
            Identifier packVertex = key.original().getVertexShader();
            if (inputs != null && packVertex != null) {
                Identifier generated = Identifier.fromNamespaceAndPath("lumen", "core/crowd_adapted/" + name);
                adapted = new org.enyo.lumen.client.render.PackProofPipelines.Adapted(
                        buildPipeline(key, Identifier.fromNamespaceAndPath("lumen", "crowd/adapted/" + name), generated),
                        ShaderType.VERTEX, packVertex,
                        source -> org.enyo.lumen.client.render.PackShaderWrapper.wrapVertex(source, inputs));
            }
            return new Variants(standard, adapted);
        });
    }

    /** The vanilla pipeline with only the vertex shader swapped and the instance buffer added. */
    private static RenderPipeline buildPipeline(PipelineKey key, Identifier location, Identifier vertexShader) {
        RenderPipeline o = key.original();
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(location)
                .withVertexShader(vertexShader)
                .withFragmentShader(o.getFragmentShader())
                .withPolygonMode(o.getPolygonMode())
                .withCull(o.isCull())
                .withShaderDefine("ACTORBOT_STRIDE", key.stride());
        // A glint layer: the piece's own mesh and vertex shader through vanilla's glint fragment shader (glint UVs only).
        if (o == RenderPipelines.GLINT) builder.withShaderDefine("LUMEN_GLINT_PASS");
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
            if (key.separateV()) builder.withShaderDefine("ACTORBOT_SEPARATE_V_SCALE");
            builder.withBindGroupLayout(BindGroupLayout.builder().withUniform("ActorbotPoses", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT).build());
        }
        ColorTargetState[] targets = o.getColorTargetStates();
        for (int i = 0; i < targets.length; i++) {
            if (targets[i] != null) builder.withColorTargetState(i, targets[i]);
            else builder.withUnusedColorTargetState(i);
        }
        builder.withDepthStencilState(o.getDepthStencilState());
        // The glint layer keeps the armour mesh's entity layout (vanilla glint uses POSITION_TEX).
        VertexFormat[] bindings = key.entityFormat() ? RenderPipelines.ARMOR_CUTOUT_NO_CULL.getVertexFormatBindings() : o.getVertexFormatBindings();
        for (int i = 0; i < bindings.length; i++) if (bindings[i] != null) builder.withVertexBinding(i, bindings[i]);
        builder.withPrimitiveTopology(o.getPrimitiveTopology());
        return builder.build();
    }

    private InstancedPlayers() {}
}
