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

public final class CrowdLod {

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

    static final int FREEZE_INTERVAL = Integer.getInteger("lumen.crowd.freezeInterval", 12);

    static final byte FULL = 0, UPDATE = 1, REPLAY = 2, SKIP = 3;

    static int frame;

    static final long CROWD_KEEP_NANOS = Long.getLong("lumen.crowd.keepMillis", 3000) * 1_000_000L;

    static final int STALE_UPDATES_PER_FRAME = Integer.getInteger("lumen.crowd.staleUpdates", 150);
    private static long lastCrowdNanos = Long.MIN_VALUE / 2;
    private static int staleBudget;
    private static long lastInstancingNanos = Long.MIN_VALUE / 2;
    private static boolean active, lod, crowded, instancing;
    private static int visiblePlayers, visiblePlayersLast;
    private static double camX, camY, camZ;
    private static float fwdX, fwdY, fwdZ;

    private static int epoch;
    private static boolean haveSnapshots;

    private static boolean planned;
    static final int VIS_KNOWN = 4, VIS_TRUE = 8;

    static final Map<Object, InstancedPlayers.Owner> OWNERS = new IdentityHashMap<>();
    static final Map<Object, InstancedPlayers.Owner> ITEM_OWNERS = new IdentityHashMap<>();
    static final Map<Object, InstancedPlayers.Owner> MODEL_OWNERS = new IdentityHashMap<>();
    private static final Map<Object, Integer> PATTERN_LAYERS = new IdentityHashMap<>();
    private static com.mojang.blaze3d.vertex.PoseStack.@Nullable Pose lastPatternPose;
    private static int lastPatternLayer;

    static final List<InstancedPlayers.Snapshot> REPLAYS = new ArrayList<>();
    private static InstancedPlayers.@Nullable Owner current;

    public static int fullLastFrame, updatedLastFrame, replayedLastFrame, frozenLastFrame, skippedLastFrame;
    private static int full, updated, replayed;
    static int frozen, skipped;

    public static void beginExtract(Camera camera) {
        frame++;
        visiblePlayersLast = visiblePlayers;
        fullLastFrame = full; updatedLastFrame = updated; replayedLastFrame = replayed;
        frozenLastFrame = frozen; skippedLastFrame = skipped;
        visiblePlayers = full = updated = replayed = frozen = skipped = 0;
        boolean eligible = InstancedPlayers.enabled() && !InstancedPlayers.lumenPackDrawsEntities();
        long now = System.nanoTime();
        if (eligible && visiblePlayersLast > CrowdOptions.LOD_THRESHOLD) lastCrowdNanos = now;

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

        if (haveSnapshots && (!eligible || !CrowdOptions.LOD && !CrowdOptions.OCCLUSION)) { epoch++; haveSnapshots = false; }
    }
    public static boolean active() { return active; }

    public static boolean instancing() { return instancing; }

    public static boolean crowded() { return crowded; }

    public static boolean testHold, testStripAll;

    private static EntityRenderState testStrip(EntityRenderState state) {
        if (testStripAll) {
            state.nameTag = null;
            state.scoreText = null;
            state.shadowPieces.clear();
        }
        return state;
    }

    static int interval(double dx, double dy, double dz, double d2) {
        if (!lod) return 1;

        int level = CrowdBudget.level;
        double near = CrowdBudget.NEAR[level];
        if (d2 < near * near) return 1;
        double d = Math.sqrt(d2);
        int tier = d < CrowdBudget.MID[level] ? CrowdBudget.MID_INTERVAL[level] : CrowdBudget.FAR_INTERVAL[level];
        if (d < FOCUS_RANGE && (dx * fwdX + dy * fwdY + dz * fwdZ) > FOCUS_COS * d) return Math.min(tier, CrowdBudget.FOCUS_INTERVAL[level]);
        return tier;
    }

    static boolean lodWanted() { return lod; }

    static InstancedPlayers.@Nullable Snapshot snapshot(Entity entity) {
        return ((CrowdPlayerData) entity).lumenCrowd$snapshot() instanceof InstancedPlayers.Snapshot s && s.epoch == epoch ? s : null;
    }

    static byte decide(Entity entity, int interval) {
        if (interval <= 1) return FULL;
        InstancedPlayers.Snapshot snap = snapshot(entity);

        boolean due = snap == null || !snap.drawable()
                || !testHold && (Math.floorMod(frame + entity.getId(), interval) == 0 || frame - snap.frame >= interval && staleBudget-- > 0);
        return due ? UPDATE : REPLAY;
    }

    static void plan(Entity entity, byte path, int visibility) {
        ((CrowdPlayerData) entity).lumenCrowd$setPlan(frame << 4 | path | visibility);
        planned = true;
        if (path == SKIP) {

            visiblePlayers++;
            InstancedPlayers.Snapshot snap = snapshot(entity);
            if (snap != null) snap.lastUsed = frame;
        }
    }

    public static boolean planning() { return planned; }

    private static int planOf(Entity entity) {
        int plan = ((CrowdPlayerData) entity).lumenCrowd$plan();
        return plan >>> 4 == (frame & 0x0FFFFFFF) ? plan & 15 : -1;
    }

    public static int plannedVisible(Entity entity) {
        if (!planned || !(entity instanceof AbstractClientPlayer)) return -1;
        int plan = planOf(entity);
        if (plan < 0) return -1;
        if ((plan & 3) == SKIP) return 0;
        if ((plan & VIS_KNOWN) != 0) return (plan & VIS_TRUE) != 0 ? 1 : 0;
        return -1;
    }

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
        if (path == SKIP) path = snap != null && snap.drawable() ? REPLAY : UPDATE;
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

    static double tagDistanceSq() { double d = CrowdOptions.CROWD_TAG_DISTANCE; return d * d; }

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

    private static boolean inPlayerSubmit;
    private static final java.util.Set<Object> PLAYER_SHIELDS = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    static boolean isPlayerShield(Object submit) { return PLAYER_SHIELDS.contains(submit); }

    public static void submitted(Object submit) {
        if (submit instanceof ModelFeatureRenderer.Submit<?> model && InstancedPlayers.enabled()) trackPatternLayer(model);
        if (inPlayerSubmit && submit instanceof ModelFeatureRenderer.Submit<?> s && s.model().getClass() == net.minecraft.client.model.object.equipment.ShieldModel.class) PLAYER_SHIELDS.add(submit);
        InstancedPlayers.Owner owner = current;
        if (owner == null) return;
        if (submit instanceof ModelFeatureRenderer.Submit<?>) {
            owner.submitted++;

            MODEL_OWNERS.put(submit, owner);
        } else if (submit instanceof ItemFeatureRenderer.Submit) {
            owner.submitted++;
            ITEM_OWNERS.put(submit, owner);
        } else if (submit instanceof net.minecraft.client.renderer.feature.TextFeatureRenderer.Submit
                || submit instanceof net.minecraft.client.renderer.feature.NameTagFeatureRenderer.Submit) {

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

    private static void trackPatternLayer(ModelFeatureRenderer.Submit<?> s) {
        if (s.model().getClass() != net.minecraft.client.model.object.equipment.ShieldModel.class) return;
        var setup = (org.enyo.lumen.mixin.client.CrowdRenderSetupAccess) (Object) ((org.enyo.lumen.mixin.client.CrowdRenderTypeStateAccess) s.renderType()).lumenCrowd$state();
        if (setup.lumenCrowd$pipeline() != net.minecraft.client.renderer.RenderPipelines.BANNER_PATTERN) return;
        com.mojang.blaze3d.vertex.PoseStack.Pose pose = s.pose();
        lastPatternLayer = lastPatternPose != null && lastPatternPose.pose().equals(pose.pose()) ? lastPatternLayer + 1 : 0;
        lastPatternPose = pose;
        PATTERN_LAYERS.put(s, lastPatternLayer);
    }

    static int patternLayer(Object submit) {
        Integer layer = PATTERN_LAYERS.get(submit);
        return layer == null ? 0 : layer;
    }

    static InstancedPlayers.@Nullable Owner ownerOfItem(Object submit) {
        return ITEM_OWNERS.isEmpty() ? null : ITEM_OWNERS.get(submit);
    }

    static void endPrepare() {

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
