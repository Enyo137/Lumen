package org.enyo.lumen.client.crowd;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import net.minecraft.client.Camera;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * Crowd level of detail: a deliberate visual trade-off, active only while more than
 * {@link CrowdOptions#LOD_THRESHOLD} other players were drawn last frame.
 *
 * <p>Players near the camera or near the crosshair are drawn exactly as before, every frame. The
 * others are re-extracted and re-posed only every 2nd (mid range) or 4th (far) frame, round robin by
 * entity id so every frame does the same share. On the frames in between, the instance data and pose
 * records of the bot's last update are drawn again, moved by how far the bot and the camera moved
 * since, so the bot still glides smoothly; only its limbs, light and hurt tint update less often.
 * LOD bots also draw no name tag and no blob shadow, on every frame, so nothing flickers.
 *
 * <p>A bot is only replayed when every submit of its last update was instanced (body, armour,
 * held items). Anything else (a cape, a trim, a shield, fire, a glowing outline) keeps it on the
 * full path, every frame.
 *
 * <p>With crowd occlusion on, {@link CrowdOcclusion} decides every player's path before the
 * extract loop ({@link #plan}): hidden players are frozen (replayed, updated every
 * {@link #FREEZE_INTERVAL} frames) or skipped (not extracted or drawn at all).
 */
public final class CrowdLod {
    /** Stands in for a bot's render state on frames where its last update is replayed. */
    public static final class Marker extends EntityRenderState {
        final InstancedPlayers.Snapshot snapshot;
        Marker(InstancedPlayers.Snapshot snapshot) { this.snapshot = snapshot; this.entityType = EntityTypes.PLAYER; }
    }

    private static final float FOCUS_COS = (float) Math.cos(Math.toRadians(Double.parseDouble(System.getProperty("lumen.crowd.lodFocusDegrees", "15"))));
    static final double NEAR = Double.parseDouble(System.getProperty("lumen.crowd.lodNear", "16"));
    private static final double FOCUS_RANGE = Double.parseDouble(System.getProperty("lumen.crowd.lodFocusRange", "64"));
    static final double MID = Double.parseDouble(System.getProperty("lumen.crowd.lodMid", "40"));
    static final int MID_INTERVAL = Integer.getInteger("lumen.crowd.lodMidInterval", 2);
    static final int FAR_INTERVAL = Integer.getInteger("lumen.crowd.lodFarInterval", 4);
    /** A hidden (frozen) player is re-posed every this many frames. */
    static final int FREEZE_INTERVAL = Integer.getInteger("lumen.crowd.freezeInterval", 12);

    /** What happens to a player this frame. */
    static final byte FULL = 0, UPDATE = 1, REPLAY = 2, SKIP = 3;

    static int frame;
    /** How long a crowd stays "in view" after it was last seen, while still loaded (wall time: frames are fast while looking away). */
    static final long CROWD_KEEP_NANOS = Long.getLong("lumen.crowd.keepMillis", 3000) * 1_000_000L;
    /** Early updates of stale snapshots per frame (see decide). */
    static final int STALE_UPDATES_PER_FRAME = Integer.getInteger("lumen.crowd.staleUpdates", 150);
    private static long lastCrowdNanos = Long.MIN_VALUE / 2;
    private static int staleBudget;
    private static long lastInstancingNanos = Long.MIN_VALUE / 2;
    private static boolean active, lod, crowded, instancing;
    private static int visiblePlayers, visiblePlayersLast;
    private static double camX, camY, camZ;
    private static float fwdX, fwdY, fwdZ;

    /**
     * Snapshots live on the player (CrowdPlayerData); bumping the epoch drops them all at once
     * (when crowd LOD and occlusion switch off). They are freed with their player.
     */
    private static int epoch;
    private static boolean haveSnapshots;
    /**
     * This frame's decision per player, from the occlusion pre-pass, kept on the player and stamped
     * with the frame: bits 0-1 the path (FULL, UPDATE, REPLAY, SKIP), bit 2 "vanilla's visibility
     * test was run" and bit 3 its result.
     */
    private static boolean planned;
    static final int VIS_KNOWN = 4, VIS_TRUE = 8;
    /** Bots updated this frame on the LOD path, by render state; their instances are captured at finishPrepare. */
    static final Map<Object, InstancedPlayers.Owner> OWNERS = new IdentityHashMap<>();
    static final Map<Object, InstancedPlayers.Owner> ITEM_OWNERS = new IdentityHashMap<>();
    static final Map<Object, InstancedPlayers.Owner> MODEL_OWNERS = new IdentityHashMap<>();
    private static final Map<Object, Integer> PATTERN_LAYERS = new IdentityHashMap<>();
    private static com.mojang.blaze3d.vertex.PoseStack.@Nullable Pose lastPatternPose;
    private static int lastPatternLayer;
    /** Snapshots to draw again this frame (their {@code now} offsets are set). */
    static final List<InstancedPlayers.Snapshot> REPLAYS = new ArrayList<>();
    private static InstancedPlayers.@Nullable Owner current;

    public static int fullLastFrame, updatedLastFrame, replayedLastFrame, frozenLastFrame, skippedLastFrame;
    private static int full, updated, replayed;
    static int frozen, skipped;

    /** LevelExtractor.extractVisibleEntities start. */
    public static void beginExtract(Camera camera) {
        frame++;
        visiblePlayersLast = visiblePlayers;
        fullLastFrame = full; updatedLastFrame = updated; replayedLastFrame = replayed;
        frozenLastFrame = frozen; skippedLastFrame = skipped;
        visiblePlayers = full = updated = replayed = frozen = skipped = 0;
        boolean eligible = InstancedPlayers.enabled() && !InstancedPlayers.lumenPackDrawsEntities();
        long now = System.nanoTime();
        if (eligible && visiblePlayersLast > CrowdOptions.LOD_THRESHOLD) lastCrowdNanos = now;
        // A crowd seen in the last few seconds that is still loaded counts as in view: flicking the camera
        // back to it (mace PvP) must not land on a frame where every player takes the full vanilla path.
        var level = net.minecraft.client.Minecraft.getInstance().level;
        crowded = eligible && (visiblePlayersLast > CrowdOptions.LOD_THRESHOLD
                || now - lastCrowdNanos < CROWD_KEEP_NANOS && level != null && level.players().size() > CrowdOptions.LOD_THRESHOLD);
        int few = CrowdOptions.INSTANCING_THRESHOLD;
        if (visiblePlayersLast >= few) lastInstancingNanos = now;
        instancing = crowded || eligible && (visiblePlayersLast >= few
                || now - lastInstancingNanos < CROWD_KEEP_NANOS && level != null && level.players().size() > few);
        staleBudget = STALE_UPDATES_PER_FRAME;
        lod = CrowdOptions.LOD && crowded;
        active = lod || CrowdOptions.OCCLUSION && crowded;
        planned = false;
        Vec3 c = camera.position();
        camX = c.x; camY = c.y; camZ = c.z;
        Vector3fc f = camera.forwardVector();
        fwdX = f.x(); fwdY = f.y(); fwdZ = f.z();
        // Snapshots outlive a moment without a crowd (they refresh in turn when it comes back); they are
        // dropped only when crowd LOD and occlusion can't run at all (switched off, no instancing, a pack).
        if (haveSnapshots && (!eligible || !CrowdOptions.LOD && !CrowdOptions.OCCLUSION)) { epoch++; haveSnapshots = false; }
    }
    public static boolean active() { return active; }

    /** Enough players in view (now or a moment ago) for instancing to be worth it; see {@link CrowdOptions#INSTANCING_THRESHOLD}. */
    public static boolean instancing() { return instancing; }

    /** More than the threshold of other players were in view last frame, with instancing on and no Lumen pack drawing entities. */
    public static boolean crowded() { return crowded; }

    /**
     * Test only. testHold: once a LOD bot has a valid snapshot it is never updated again, so every
     * LOD bot is a pure replay (checks the replay offset after the camera moves). testStripAll:
     * every player drops its name tag and shadow, as LOD bots do, so LOD on and off can be compared.
     */
    public static boolean testHold, testStripAll;

    private static EntityRenderState testStrip(EntityRenderState state) {
        if (testStripAll) {
            state.nameTag = null;
            state.scoreText = null;
            state.shadowPieces.clear();
        }
        return state;
    }

    /** The LOD interval for a camera-relative offset (to the bot's middle): 1 means drawn in full. */
    static int interval(double dx, double dy, double dz, double d2) {
        if (!lod) return 1;
        // The adaptive level (CrowdBudget) picks the tiers; level 0 is the original fixed LOD.
        int level = CrowdBudget.level;
        double near = CrowdBudget.NEAR[level];
        if (d2 < near * near) return 1;
        double d = Math.sqrt(d2);
        int tier = d < CrowdBudget.MID[level] ? CrowdBudget.MID_INTERVAL[level] : CrowdBudget.FAR_INTERVAL[level];
        if (d < FOCUS_RANGE && (dx * fwdX + dy * fwdY + dz * fwdZ) > FOCUS_COS * d) return Math.min(tier, CrowdBudget.FOCUS_INTERVAL[level]);
        return tier;
    }

    /** Crowd LOD applies this frame (switched on and a crowd in view). */
    static boolean lodWanted() { return lod; }

    static InstancedPlayers.@Nullable Snapshot snapshot(Entity entity) {
        return ((CrowdPlayerData) entity).lumenCrowd$snapshot() instanceof InstancedPlayers.Snapshot s && s.epoch == epoch ? s : null;
    }

    /** FULL, UPDATE or REPLAY for a bot with this LOD interval (1 = FULL). */
    static byte decide(Entity entity, int interval) {
        if (interval <= 1) return FULL;
        InstancedPlayers.Snapshot snap = snapshot(entity);
        // Each player updates on its turn (round robin). One whose snapshot went stale while it was out of
        // view also updates early, but only up to a budget per frame, so looking back at a crowd spreads
        // the catch-up over a few frames instead of updating everyone at once.
        boolean due = snap == null || !snap.drawable()
                || !testHold && (Math.floorMod(frame + entity.getId(), interval) == 0 || frame - snap.frame >= interval && staleBudget-- > 0);
        return due ? UPDATE : REPLAY;
    }

    /** The pre-pass's decision for a player this frame. */
    static void plan(Entity entity, byte path, int visibility) {
        ((CrowdPlayerData) entity).lumenCrowd$setPlan(frame << 4 | path | visibility);
        planned = true;
        if (path == SKIP) {
            // Counted as in view, so the crowd gate doesn't flip because hidden bots aren't extracted.
            visiblePlayers++;
            InstancedPlayers.Snapshot snap = snapshot(entity);
            if (snap != null) snap.lastUsed = frame;
        }
    }

    /** True while this frame's extraction follows a crowd plan (the occlusion pre-pass ran). */
    public static boolean planning() { return planned; }

    /** This frame's plan bits for a player, or -1. */
    private static int planOf(Entity entity) {
        int plan = ((CrowdPlayerData) entity).lumenCrowd$plan();
        return plan >>> 4 == (frame & 0x0FFFFFFF) ? plan & 15 : -1;
    }

    /**
     * Wraps vanilla's visibility test in extractVisibleEntities. A player the pre-pass planned is
     * answered from its plan: skipped players are "not visible" (so they're not extracted), others
     * get the result the pre-pass already computed, or the test runs now.
     */
    public static int plannedVisible(Entity entity) {
        if (!planned || !(entity instanceof AbstractClientPlayer)) return -1;
        int plan = planOf(entity);
        if (plan < 0) return -1;
        if ((plan & 3) == SKIP) return 0;
        if ((plan & VIS_KNOWN) != 0) return (plan & VIS_TRUE) != 0 ? 1 : 0;
        return -1;
    }

    /** Wraps LevelExtractor's per-entity extraction for visible entities. */
    public static EntityRenderState extract(Entity entity, float partialTicks, BiFunction<Entity, Float, EntityRenderState> original) {
        if (!(entity instanceof AbstractClientPlayer)) return original.apply(entity, partialTicks);
        visiblePlayers++;
        if (!active) return testStrip(original.apply(entity, partialTicks));
        Vec3 p = entity.getPosition(partialTicks);
        int plan = planned ? planOf(entity) : -1;
        byte path;
        if (plan >= 0) {
            path = (byte) (plan & 3);
        } else {
            double dx = p.x - camX, dy = p.y + entity.getBbHeight() * 0.5 - camY, dz = p.z - camZ;
            path = decide(entity, interval(dx, dy, dz, dx * dx + dy * dy + dz * dz));
        }
        InstancedPlayers.Snapshot snap = snapshot(entity);
        if (path == SKIP) path = snap != null && snap.drawable() ? REPLAY : UPDATE; // only if the visibility wrap was bypassed
        if (path == FULL) { full++; return testStrip(original.apply(entity, partialTicks)); }
        if (path == REPLAY && snap != null && snap.drawable()) {
            Marker marker = snap.marker;
            marker.x = p.x; marker.y = p.y; marker.z = p.z;
            double dx = p.x - camX, dy = p.y + entity.getBbHeight() * 0.5 - camY, dz = p.z - camZ;
            marker.distanceToCameraSq = dx * dx + dy * dy + dz * dz;
            snap.lastUsed = frame;
            replayed++;
            return marker;
        }
        EntityRenderState state = original.apply(entity, partialTicks);
        // LOD bots draw no blob shadow (it would flicker on replayed frames). Their name tag stays within
        // the crowd name-tag distance and is drawn again from this state on replayed frames (submitReplayTag).
        boolean tag = state.nameTag != null && state.distanceToCameraSq < tagDistanceSq();
        if (!tag) { state.nameTag = null; state.scoreText = null; }
        state.shadowPieces.clear();
        if (snap == null) {
            snap = new InstancedPlayers.Snapshot();
            snap.marker = new Marker(snap);
            snap.epoch = epoch;
            ((CrowdPlayerData) entity).lumenCrowd$setSnapshot(snap);
            haveSnapshots = true;
        }
        snap.tagState = tag ? state : null;
        snap.lastUsed = frame;
        OWNERS.put(state, snap.owner.reset());
        updated++;
        return state;
    }

    /** Squared crowd name-tag distance (Player Rendering setting; 0 hides LOD players' tags). */
    static double tagDistanceSq() { double d = CrowdOptions.CROWD_TAG_DISTANCE; return d * d; }

    /**
     * A replayed player's name tag, from the render state of its last update, through the same vanilla
     * path as EntityRenderDispatcher.submit would take (render offset, then the renderer's name display),
     * at the player's current camera-relative position. Its name tag doesn't flicker between updates.
     */
    public static void submitReplayTag(net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher, Marker marker,
            net.minecraft.client.renderer.state.level.CameraRenderState camera, double x, double y, double z,
            com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.SubmitNodeCollector collector) {
        EntityRenderState state = marker.snapshot.tagState;
        if (state == null || state.nameTag == null || marker.distanceToCameraSq >= tagDistanceSq()) return;
        @SuppressWarnings({"rawtypes", "unchecked"})
        net.minecraft.client.renderer.entity.EntityRenderer renderer = (net.minecraft.client.renderer.entity.EntityRenderer) dispatcher.getRenderer(state);
        @SuppressWarnings("unchecked") Vec3 offset = renderer.getRenderOffset(state);
        poseStack.pushPose();
        poseStack.translate(x + offset.x, y + offset.y, z + offset.z);
        ((org.enyo.lumen.mixin.client.CrowdEntityRendererAccess) renderer).lumenCrowd$submitNameDisplay(state, poseStack, collector, camera);
        poseStack.popPose();
    }

    /** EntityRenderDispatcher.submit start; returns true when the state is a replay marker (skip vanilla). */
    public static boolean beginSubmit(EntityRenderState state, double x, double y, double z) {
        inPlayerSubmit = state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState;
        if (state instanceof Marker marker) {
            InstancedPlayers.Snapshot s = marker.snapshot;
            s.nowX = x; s.nowY = y; s.nowZ = z;
            REPLAYS.add(s);
            return true;
        }
        if (OWNERS.isEmpty()) return false;
        InstancedPlayers.Owner owner = OWNERS.get(state);
        if (owner != null) {
            owner.relX = x; owner.relY = y; owner.relZ = z;
            current = owner;
        }
        return false;
    }

    public static void endSubmit() { current = null; inPlayerSubmit = false; }

    /** True while EntityRenderDispatcher.submit runs for a player (shields are only instanced from there). */
    private static boolean inPlayerSubmit;
    private static final java.util.Set<Object> PLAYER_SHIELDS = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    /** A shield model submit made while a player entity was being submitted. */
    static boolean isPlayerShield(Object submit) { return PLAYER_SHIELDS.contains(submit); }

    /** Every feature submit (SimpleFeatureRenderPhase / TranslucentFeatureRenderPhase). */
    public static void submitted(Object submit) {
        if (submit instanceof ModelFeatureRenderer.Submit<?> model && InstancedPlayers.enabled()) trackPatternLayer(model);
        if (inPlayerSubmit && submit instanceof ModelFeatureRenderer.Submit<?> s && s.model().getClass() == net.minecraft.client.model.object.equipment.ShieldModel.class) PLAYER_SHIELDS.add(submit);
        InstancedPlayers.Owner owner = current;
        if (owner == null) return;
        if (submit instanceof ModelFeatureRenderer.Submit<?>) {
            owner.submitted++;
            // By submit, not render state: a shield and its layers are submitted with a shared Unit state.
            MODEL_OWNERS.put(submit, owner);
        } else if (submit instanceof ItemFeatureRenderer.Submit) {
            owner.submitted++;
            ITEM_OWNERS.put(submit, owner);
        } else if (submit instanceof net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit
                || submit instanceof net.minecraft.client.renderer.feature.NameTagFeatureRenderer.Submit) {
            // Its name tag: not stored, it is submitted again from the state on replayed frames (submitReplayTag).
        } else {
            owner.foreign = true;
            if (CrowdDiagnostics.on) CrowdDiagnostics.blocker("other " + submit.getClass().getName());
        }
    }

    static InstancedPlayers.@Nullable Owner ownerOf(Object state) {
        return OWNERS.isEmpty() ? null : OWNERS.get(state);
    }

    static InstancedPlayers.@Nullable Owner ownerOfModel(Object submit) {
        return MODEL_OWNERS.isEmpty() ? null : MODEL_OWNERS.get(submit);
    }

    /**
     * A shield's banner pattern layers are submitted one after another, each in the next order group,
     * all under the shield's pose: a pattern submit with the same pose as the previous one is the next
     * layer of the same shield, otherwise the first layer of another.
     */
    private static void trackPatternLayer(ModelFeatureRenderer.Submit<?> s) {
        if (s.model().getClass() != net.minecraft.client.model.object.equipment.ShieldModel.class) return;
        var setup = (org.enyo.lumen.mixin.client.CrowdRenderSetupAccess) (Object) ((org.enyo.lumen.mixin.client.CrowdRenderTypeStateAccess) s.renderType()).lumenCrowd$state();
        if (setup.lumenCrowd$pipeline() != net.minecraft.client.renderer.RenderPipelines.BANNER_PATTERN) return;
        com.mojang.blaze3d.vertex.PoseStack.Pose pose = s.pose();
        lastPatternLayer = lastPatternPose != null && lastPatternPose.pose().equals(pose.pose()) ? lastPatternLayer + 1 : 0;
        lastPatternPose = pose;
        PATTERN_LAYERS.put(s, lastPatternLayer);
    }

    /** The banner pattern layer of a shield pattern submit (0 if unknown). */
    static int patternLayer(Object submit) {
        Integer layer = PATTERN_LAYERS.get(submit);
        return layer == null ? 0 : layer;
    }

    static InstancedPlayers.@Nullable Owner ownerOfItem(Object submit) {
        return ITEM_OWNERS.isEmpty() ? null : ITEM_OWNERS.get(submit);
    }

    /** After the frame's instances were captured and replayed (or instancing is off). */
    static void endPrepare() {
        // IdentityHashMap.clear() zeroes its whole table even when empty, and the GUI prepares many times a
        // frame (animated item icons): only clear what holds something.
        if (!OWNERS.isEmpty()) OWNERS.clear();
        if (!ITEM_OWNERS.isEmpty()) ITEM_OWNERS.clear();
        if (!MODEL_OWNERS.isEmpty()) MODEL_OWNERS.clear();
        if (!PATTERN_LAYERS.isEmpty()) PATTERN_LAYERS.clear();
        if (!PLAYER_SHIELDS.isEmpty()) PLAYER_SHIELDS.clear();
        lastPatternPose = null;
        REPLAYS.clear();
        current = null;
    }

    private CrowdLod() {}
}
