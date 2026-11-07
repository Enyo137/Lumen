package org.enyo.lumen.client.crowd;

import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

/**
 * Crowd occlusion: which players are completely hidden behind other players, decided on the CPU
 * before entity extraction, so a hidden bot can skip extraction, posing and submission.
 *
 * <p>Each frame, in {@code extractVisibleEntities} before its loop, every player's crowd LOD path
 * is decided first (full, update or replay; {@link CrowdLod#decide}). Then the inner boxes of
 * nearby players that will be drawn are rasterized into a small {@link OcclusionBuffer} on the
 * worker threads: from this frame's state ({@link CrowdBodyBoxes#occluders}) for players
 * extracted now, from the stored pose record for players replayed ({@link CrowdBodyBoxes#fromRecord}),
 * since that is what will be drawn. Then each farther player's outer box is tested:
 * <ul>
 * <li>hidden with its body box: <b>frozen</b>, drawn from its last update, re-posed every
 *     {@link CrowdLod#FREEZE_INTERVAL} frames (a wrong answer only shows a stiff bot);</li>
 * <li>hidden with its any-pose box, also when grown, and at least {@link #FAR} away: <b>not drawn</b>.</li>
 * </ul>
 * Only while crowd LOD's gate holds (more than 100 other players in view, instancing on, no Lumen
 * pack drawing entities), and never within {@link #NEVER} blocks.
 *
 * <p>Why the buffer stays valid when hidden players are frozen or not drawn: a hidden player's own
 * boxes lie inside its outer box, and every pixel of that box's rectangle already holds something
 * strictly nearer than the box's nearest point. So its writes never set any pixel's depth, and
 * whatever it is drawn as (or not drawn) no other decision depended on it.
 */
public final class CrowdOcclusion {
    /** -Dlumen.crowd.occlusionCount=true: classify and count every frame (debug) even with occlusion off, without acting on it. */
    public static boolean COUNT = Boolean.getBoolean("lumen.crowd.occlusionCount");
    static final int WIDTH = Integer.getInteger("lumen.crowd.occlusionWidth", 256);
    /** Players nearer than this are never hidden. */
    static final double NEVER = Double.parseDouble(System.getProperty("lumen.crowd.occlusionNever", "8"));
    /**
     * Only players nearer than this occlude. Any range is safe (see the class comment): the
     * occluder that sets a pixel's depth is never hidden itself.
     */
    static final double OCCLUDER_RANGE = Double.parseDouble(System.getProperty("lumen.crowd.occluderRange", "96"));
    /** Hidden players at least this far (and deep in the crowd) are not drawn at all; nearer ones are frozen. */
    static final double FAR = Double.parseDouble(System.getProperty("lumen.crowd.occlusionFar", "24"));
    /** Below this share of covered pixels, nothing is tested (looking down on a crowd hides almost nothing). */
    static final float MIN_COVERAGE = Float.parseFloat(System.getProperty("lumen.crowd.occlusionMinCoverage", "0.02"));
    /** The buffer's field of view is the camera's, widened by this factor (only for coverage; anything off the buffer is visible). */
    private static final float FOV_PAD = 1.1f;
    /** "Deep" occludees are still hidden with their box grown by this much (blocks) and 2 more pixels. */
    static final float DEEP_GROW_XZ = 1.0f, DEEP_GROW_Y = 0.5f;
    /** A pass that hides less than this share of the players it tests is not repeated for BACKOFF_FRAMES frames. */
    static final float BACKOFF_SHARE = Float.parseFloat(System.getProperty("lumen.crowd.occlusionBackoffShare", "0.02"));
    static final int BACKOFF_FRAMES = Integer.getInteger("lumen.crowd.occlusionBackoffFrames", 15);
    private static int backoffUntil;

    private static OcclusionBuffer buffer;
    private static float[] corners = new float[3 * 24 * 256];
    private static int boxCount;
    /**
     * Occludee boxes around the feet, {half width, min y, max y}: REACH holds any pose (a weapon
     * swung overhead), BODY the body and armour only (no arms or item reach).
     */
    static final float[][] BOXES = {
            {CrowdBodyBoxes.OUTER_HALF_WIDTH, CrowdBodyBoxes.OUTER_MIN_Y, CrowdBodyBoxes.OUTER_MAX_Y},
            {0.5f, -0.05f, 2.05f}};
    static final int REACH = 0, BODY = 1;
    /** Per occludee: camera-relative feet (3), one tick of motion (3). */
    private static final int TEST = 6;
    private static float[] tests = new float[TEST * 1024];
    private static float[] testDistance = new float[1024];
    private static int[] testInterval = new int[1024];
    private static AbstractClientPlayer[] testPlayer = new AbstractClientPlayer[1024];
    private static byte[] testPath = new byte[1024], testVis = new byte[1024];
    /** Per test, 2 bits per box variant: hidden, deep. */
    private static byte[] results = new byte[1024];
    private static int testCount;
    private static OcclusionBuffer.Scratch[] scratch = new OcclusionBuffer.Scratch[0];
    private static final int[] SLOTS = {-1, -1, -1, -1};

    // Stats of the last frame that ran, for the bench and the debug count.
    public static int framesRun, occluders, recordOccluders, tested, earlyOuts, frozen, skipped, backedOff;
    public static float coverage, erodedBy, eyeOffset;
    /** Hidden players per box variant by distance band [8,16), [16,24), [24,40), [40,inf); deep ones beyond FAR. */
    public static final int[][] hiddenBy = new int[2][4];
    public static final int[] deepFarBy = new int[2];
    public static long nanos, nanosTotal, framesTotal;
    /** Debug: the next frame copies its depth buffer here as {width, height, depth...}. */
    /** Test only: the partial tick bench players are extracted at (-1: off), see CrowdPinPartialTickMixin. */
    public static float testPartialTick = -1f;
    /** Test only: hidden players are never frozen (only "not drawn" applies), so on vs off differ only by wrongly hidden players. */
    public static boolean testNoFreeze;
    public static volatile boolean dumpRequested;
    public static float @org.jspecify.annotations.Nullable [] lastDump;

    /** True when the pre-pass acts this frame (crowd gate held, occlusion on). */
    static boolean acting() { return CrowdOptions.OCCLUSION && CrowdLod.crowded(); }

    /**
     * Called in LevelExtractor.extractVisibleEntities before its entity loop (after the view scale
     * is set), and after {@link CrowdLod#beginExtract}.
     */
    public static void prepare(LevelExtractor extractor, Camera camera, Frustum frustum, DeltaTracker deltaTracker) {
        boolean act = acting();
        if (!act && !(COUNT && CrowdLod.crowded())) return;
        // The last pass hid almost nothing (looking at the crowd from in front or above): wait a while
        // before trying again. Hiding nothing is always safe; a pass costs ~1 µs per player.
        if (act && !COUNT && CrowdLod.frame < backoffUntil) { backedOff++; return; }
        long start = System.nanoTime();
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
        if (w <= 0 || h <= 0) return;
        int bh = Math.max(16, Math.round(WIDTH * (float) h / w));
        if (buffer == null || buffer.width != WIDTH || buffer.height != bh) buffer = new OcclusionBuffer(WIDTH, bh);
        OcclusionBuffer b = buffer;
        Vector3fc f = camera.forwardVector(), up = camera.upVector(), left = camera.leftVector();
        float tanY = (float) Math.tan(Math.toRadians(camera.getFov() * 0.5)) * FOV_PAD, tanX = tanY * w / h;
        b.setView(f.x(), f.y(), f.z(), -left.x(), -left.y(), -left.z(), up.x(), up.y(), up.z(), tanX, tanY);
        b.clear();

        // View bobbing moves the eye after camera.position() (GameRenderer.bobView, folded into the
        // projection). Only the eye's position matters for what hides what (rotations and the
        // projection keep rays through the eye), so everything below is relative to the real eye.
        // Occluders shrink by a little for float error.
        float eyeX = 0f, eyeY = 0f, eyeZ = 0f, erode = 0f;
        if (mc.options.bobView().get() && camera.entity() instanceof AbstractClientPlayer viewer) {
            float cpt = camera.getCameraEntityPartialTicks(deltaTracker);
            var avatar = viewer.avatarState();
            float walk = avatar.getBackwardsInterpolatedWalkDistance(cpt), bob = avatar.getInterpolatedBob(cpt);
            if (bob != 0f) {
                float[] eye = new float[3];
                bobbedEye(walk, bob, left, up, f, eye);
                eyeX = eye[0]; eyeY = eye[1]; eyeZ = eye[2];
                erode = 1e-3f + 0.02f * (float) Math.sqrt(eyeX * eyeX + eyeY * eyeY + eyeZ * eyeZ);
            }
        }
        eyeOffset = (float) Math.sqrt(eyeX * eyeX + eyeY * eyeY + eyeZ * eyeZ);
        erodedBy = erode;
        SLOTS[0] = PlayerMesh.slotFor("body");
        SLOTS[1] = PlayerMesh.slotFor("head");
        SLOTS[2] = PlayerMesh.slotFor("right_leg");
        SLOTS[3] = PlayerMesh.slotFor("left_leg");

        Vec3 cam = camera.position();
        double camX = cam.x, camY = cam.y, camZ = cam.z;
        var tickRate = level.tickRateManager();
        long fade = net.minecraft.util.Util.toMillis(mc.options.chunkSectionFadeInTime().get());
        List<AbstractClientPlayer> players = level.players();
        boxCount = 0;
        testCount = 0;
        int fromRecords = 0;
        double occluderRange2 = OCCLUDER_RANGE * OCCLUDER_RANGE, never2 = NEVER * NEVER;
        for (int i = 0, n = players.size(); i < n; i++) {
            AbstractClientPlayer p = players.get(i);
            // Left to vanilla's loop as they are: the local player, the camera, and bots on their first tick (old position not set yet).
            if (p instanceof LocalPlayer || p == camera.entity() || p.isRemoved() || p.tickCount == 0) continue;
            float pt = deltaTracker.getGameTimeDeltaPartialTick(!tickRate.isEntityFrozen(p));
            // Where the renderer puts it (EntityRenderer.extractRenderState).
            double px = Mth.lerp(pt, p.xOld, p.getX()), py = Mth.lerp(pt, p.yOld, p.getY()), pz = Mth.lerp(pt, p.zOld, p.getZ());
            float rx = (float) (px - camX) - eyeX, ry = (float) (py - camY) - eyeY, rz = (float) (pz - camZ) - eyeZ;
            float cy = ry + p.getBbHeight() * 0.5f;
            double d2 = rx * rx + cy * cy + rz * rz;
            int interval = CrowdLod.interval(rx, cy, rz, d2);
            byte path = CrowdLod.decide(p, interval);
            // In front of the camera at all (the buffer can't see behind it anyway).
            boolean ahead = rx * f.x() + ry * f.y() + rz * f.z() > -3f;
            int vis = 0;
            if (ahead && d2 < occluderRange2) {
                boolean visible = extractor.isEntityVisible(p, frustum, camX, camY, camZ, pt, fade);
                vis = CrowdLod.VIS_KNOWN | (visible ? CrowdLod.VIS_TRUE : 0);
                if (visible) {
                    if (corners.length < (boxCount + 4) * 24) corners = Arrays.copyOf(corners, corners.length * 2);
                    InstancedPlayers.Snapshot snap = path == CrowdLod.REPLAY ? CrowdLod.snapshot(p) : null;
                    if (snap != null) {
                        // Drawn from its record, moved as the replay moves it (to getPosition, see CrowdLod.extract).
                        if (snap.bodyRecord >= 0) {
                            Vec3 now = p.getPosition(pt);
                            float dx = (float) (now.x - camX - snap.capX) - eyeX, dy = (float) (now.y - camY - snap.capY) - eyeY, dz = (float) (now.z - camZ - snap.capZ) - eyeZ;
                            int added = CrowdBodyBoxes.fromRecord(snap.records, snap.bodyRecord * PlayerMesh.POSE_STRIDE * 4, SLOTS, dx, dy, dz, erode, corners, boxCount * 24);
                            boxCount += added;
                            fromRecords += added;
                        }
                    } else if (occluderPose(p, pt)) {
                        float headRot = Mth.rotLerp(pt, p.yHeadRotO, p.yHeadRot);
                        float bodyRot = Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot);
                        boolean legs = p.walkAnimation.speed(testPartialTick >= 0f ? testPartialTick : pt) < 0.005f;
                        boxCount += CrowdBodyBoxes.occluders(rx, ry, rz, bodyRot, Mth.wrapDegrees(headRot - bodyRot), p.getXRot(pt), legs, erode, corners, boxCount * 24);
                    }
                }
            }
            if (!ahead || d2 < never2 || !occludeePose(p, mc) || (vis & CrowdLod.VIS_KNOWN) != 0 && (vis & CrowdLod.VIS_TRUE) == 0) {
                if (act) CrowdLod.plan(p, path, vis);
                continue;
            }
            if (testCount == testDistance.length) {
                int size = testCount * 2;
                tests = Arrays.copyOf(tests, size * TEST);
                testDistance = Arrays.copyOf(testDistance, size);
                testPlayer = Arrays.copyOf(testPlayer, size);
                testInterval = Arrays.copyOf(testInterval, size);
                testPath = Arrays.copyOf(testPath, size);
                testVis = Arrays.copyOf(testVis, size);
                results = Arrays.copyOf(results, size);
            }
            int at = testCount * TEST;
            tests[at] = rx; tests[at + 1] = ry; tests[at + 2] = rz;
            // One tick of movement, and a little more.
            tests[at + 3] = (float) Math.abs(p.getX() - p.xOld) + 0.05f;
            tests[at + 4] = (float) Math.abs(p.getY() - p.yOld) + 0.05f;
            tests[at + 5] = (float) Math.abs(p.getZ() - p.zOld) + 0.05f;
            testDistance[testCount] = (float) Math.sqrt(d2);
            testPlayer[testCount] = p;
            testInterval[testCount] = interval;
            testPath[testCount] = path;
            testVis[testCount] = (byte) vis;
            testCount++;
        }

        int parts = PoseWorkers.parts();
        if (scratch.length < parts) {
            scratch = new OcclusionBuffer.Scratch[parts];
            for (int i = 0; i < parts; i++) scratch[i] = new OcclusionBuffer.Scratch();
        }
        int boxes = boxCount, rows = b.height;
        float[] c = corners;
        if (boxes > 0) {
            PoseWorkers.split(part -> {
                int from = rows * part / parts, to = rows * (part + 1) / parts;
                OcclusionBuffer.Scratch s = scratch[part];
                for (int k = 0; k < boxes; k++) b.occluder(c, k * 24, from, to, s);
            });
        }
        coverage = b.coverage();
        if (dumpRequested) {
            dumpRequested = false;
            lastDump = new float[b.depth.length + 2];
            lastDump[0] = b.width; lastDump[1] = b.height;
            System.arraycopy(b.depth, 0, lastDump, 2, b.depth.length);
        }
        occluders = boxes;
        recordOccluders = fromRecords;
        tested = testCount;
        for (int[] band : hiddenBy) Arrays.fill(band, 0);
        Arrays.fill(deepFarBy, 0);
        int count = testCount;
        if (coverage < MIN_COVERAGE) {
            earlyOuts++;
            Arrays.fill(results, 0, count, (byte) 0);
        } else {
            float[] t = tests;
            float[] dist = testDistance;
            boolean all = COUNT;
            float far = (float) FAR;
            PoseWorkers.split(part -> {
                int from = count * part / parts, to = count * (part + 1) / parts;
                for (int k = from; k < to; k++) {
                    int at = k * TEST;
                    int r = 0;
                    // The small body box first: it's hidden whenever the any-pose box is.
                    for (int v = BODY; v >= REACH; v--) {
                        float[] box = BOXES[v];
                        float x0 = t[at] - box[0] - t[at + 3], y0 = t[at + 1] + box[1] - t[at + 4], z0 = t[at + 2] - box[0] - t[at + 5];
                        float x1 = t[at] + box[0] + t[at + 3], y1 = t[at + 1] + box[2] + t[at + 4], z1 = t[at + 2] + box[0] + t[at + 5];
                        if (!b.hidden(x0, y0, z0, x1, y1, z1, 1)) break;
                        r |= 1 << (v * 2);
                        if (v == BODY && !all && dist[k] < far) break; // frozen either way; reach and depth only matter for "not drawn"
                        if ((v == REACH || all) && b.hidden(x0 - DEEP_GROW_XZ, y0 - DEEP_GROW_Y, z0 - DEEP_GROW_XZ, x1 + DEEP_GROW_XZ, y1 + DEEP_GROW_Y, z1 + DEEP_GROW_XZ, 3)) r |= 2 << (v * 2);
                    }
                    results[k] = (byte) r;
                }
            });
        }
        int frozenNow = 0, skippedNow = 0;
        for (int k = 0; k < count; k++) {
            int r = results[k];
            float d = testDistance[k];
            int band = d < 16 ? 0 : d < FAR ? 1 : d < 40 ? 2 : 3;
            for (int v = 0; v < BOXES.length; v++) {
                if ((r >> (v * 2) & 1) == 0) continue;
                hiddenBy[v][band]++;
                if ((r >> (v * 2) & 2) != 0 && d >= FAR) deepFarBy[v]++;
            }
            if (!act) continue;
            byte path = testPath[k];
            if ((r >> (BODY * 2) & 1) != 0) {
                if (d >= FAR && (r >> (REACH * 2) & 3) == 3) {
                    path = CrowdLod.SKIP;
                    skippedNow++;
                } else if (!testNoFreeze) {
                    // Frozen: replayed, re-posed every FREEZE_INTERVAL frames.
                    path = CrowdLod.decide(testPlayer[k], Math.max(CrowdLod.FREEZE_INTERVAL, testInterval[k]));
                    frozenNow++;
                }
            }
            CrowdLod.plan(testPlayer[k], path, testVis[k]);
        }
        frozen = frozenNow;
        skipped = skippedNow;
        CrowdLod.frozen = frozenNow;
        CrowdLod.skipped = skippedNow;
        if (act && (frozenNow + skippedNow) < BACKOFF_SHARE * count) backoffUntil = CrowdLod.frame + BACKOFF_FRAMES;
        Arrays.fill(testPlayer, 0, count, null);
        framesRun++;
        nanos = System.nanoTime() - start;
        nanosTotal += nanos;
        framesTotal++;
    }

    /**
     * Where view bobbing puts the eye, relative to the camera position, in world axes: the same
     * calls as GameRenderer.bobView (translate, then roll and pitch), inverted, applied to the
     * view-space origin. The hurt tilt comes before them and only rotates about the eye.
     */
    static void bobbedEye(float walk, float bob, Vector3fc left, Vector3fc up, Vector3fc forward, float[] out) {
        com.mojang.blaze3d.vertex.PoseStack stack = new com.mojang.blaze3d.vertex.PoseStack();
        stack.translate(Mth.sin((double) (walk * (float) Math.PI)) * bob * 0.5F, -Math.abs(Mth.cos((double) (walk * (float) Math.PI)) * bob), 0.0F);
        stack.rotateDegrees(com.mojang.math.Axis.ZP, Mth.sin((double) (walk * (float) Math.PI)) * bob * 3.0F);
        stack.rotateDegrees(com.mojang.math.Axis.XP, Math.abs(Mth.cos((double) (walk * (float) Math.PI - 0.2F)) * bob) * 5.0F);
        org.joml.Vector3f eye = new org.joml.Matrix4f(stack.last().pose()).invert().transformPosition(new org.joml.Vector3f());
        // View space: x right (-left), y up, z back (-forward).
        out[0] = -left.x() * eye.x + up.x() * eye.y - forward.x() * eye.z;
        out[1] = -left.y() * eye.x + up.y() * eye.y - forward.y() * eye.z;
        out[2] = -left.z() * eye.x + up.z() * eye.y - forward.z() * eye.z;
    }

    /**
     * LivingEntity.getScale() without its per-call hash lookup: the SCALE instance is looked up
     * once (the same getInstance that getAttribute uses) and kept on the player; AttributeMap
     * never replaces it. Players don't override sanitizeScale, so the value is the same.
     */
    private static float scale(AbstractClientPlayer p) {
        CrowdPlayerData data = (CrowdPlayerData) p;
        if (data.lumenCrowd$scale() instanceof net.minecraft.world.entity.ai.attributes.AttributeInstance cached) return (float) cached.getValue();
        var instance = p.getAttributes().getInstance(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
        if (instance == null) return p.getScale();
        data.lumenCrowd$setScale(instance);
        return (float) instance.getValue();
    }

    /** A standing, upright, scale-1, opaque player whose torso, head and legs sit where {@link CrowdBodyBoxes} puts them. */
    private static boolean occluderPose(AbstractClientPlayer p, float pt) {
        return p.getPose() == Pose.STANDING && !p.isPassenger() && p.isAlive() && p.deathTime == 0
                && !p.isFallFlying() && !p.isAutoSpinAttack() && p.getSwimAmount(pt) == 0f && !p.isFullyFrozen()
                && !p.isInvisible() && scale(p) == 1f && !p.isSpectator() && !AvatarRenderer.isPlayerUpsideDown(p);
    }

    /** A player whose drawing stays inside the outer box around its feet (and has no glowing outline, which shows through others). */
    private static boolean occludeePose(AbstractClientPlayer p, Minecraft mc) {
        Pose pose = p.getPose();
        return (pose == Pose.STANDING || pose == Pose.CROUCHING) && !p.isPassenger() && p.isAlive() && p.deathTime == 0
                && !p.isFallFlying() && !p.isAutoSpinAttack() && p.getSwimAmount(1f) == 0f && scale(p) <= 1f
                && !AvatarRenderer.isPlayerUpsideDown(p) && !p.isCurrentlyGlowing() && !mc.shouldEntityAppearGlowing(p);
    }

    private CrowdOcclusion() {}
}
