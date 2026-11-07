package org.enyo.lumen.client.crowd;

/**
 * Adaptive crowd LOD: picks how aggressive {@link CrowdLod} is from how long the game loop
 * actually takes, so a crowd costs only as much detail as the frame budget needs.
 *
 * <p>Each loop's <b>work</b> is measured on the render thread: {@code Minecraft.renderFrame} from
 * start to end (packets, client ticks and the frame) minus the frame limiter's sleep and, with
 * vsync on, minus the wait in {@code present()} (both are idle time, not cost). A smoothed work
 * time above the target steps the level up (coarser LOD) after {@link #UP_FRAMES} frames; one
 * well below it steps down after a hold that doubles every time a step down had to be undone
 * soon after, so the level settles instead of flickering between two levels.
 *
 * <p>Level 0 is the original fixed LOD. The level only applies while CrowdLod is active (more
 * than {@link CrowdOptions#LOD_THRESHOLD} players in view); without a crowd it falls back to 0.
 */
public final class CrowdBudget {
    /**
     * Per level: full-detail radius, focus-cone interval, mid range, mid interval, far interval.
     * Level 0 matches CrowdLod's original defaults (or the -Dlumen.crowd.lod* overrides).
     */
    static final double[] NEAR = {CrowdLod.NEAR, 12, 10, 8, 8, 6, 6};
    static final int[] FOCUS_INTERVAL = {1, 2, 2, 3, 4, 6, 8};
    static final double[] MID = {CrowdLod.MID, 40, 32, 24, 24, 16, 16};
    static final int[] MID_INTERVAL = {CrowdLod.MID_INTERVAL, 2, 3, 4, 6, 8, 10};
    static final int[] FAR_INTERVAL = {CrowdLod.FAR_INTERVAL, 4, 6, 8, 12, 16, 20};
    public static final int MAX_LEVEL = NEAR.length - 1;

    static final int UP_FRAMES = 12, FAST_UP_FRAMES = 3;
    /** Frames without a crowd before the level returns to 0. CrowdLod already keeps a crowd "in view" for 3 s after it leaves, so this is short. */
    static final int KEEP_FRAMES = 180;
    private static int framesUncrowded;
    private static final int DOWN_HOLD_MIN = 90, DOWN_HOLD_MAX = 1200;
    private static final double SMOOTHING = 0.15;
    /** Steps down only while the smoothed work is below this share of the target. */
    private static final double DOWN_SHARE = 0.85;

    /** The target loop rate; 0 = adaptive off (always level 0). */
    public static int targetFps = Integer.getInteger("lumen.crowd.targetFps", 60);

    static int level;
    private static double smoothedMs;
    private static int framesAtLevel, downHold = DOWN_HOLD_MIN;
    private static boolean steppedDown;
    private static long loopStart, idleNanos, idleStart;
    public static double lastWorkMs;

    /** The current level (0 = original LOD). */
    public static int level() { return level; }
    public static double smoothedMs() { return smoothedMs; }

    /** Minecraft.renderFrame start. */
    public static void frameStart() {
        loopStart = System.nanoTime();
        idleNanos = 0;
    }

    /** Before an idle wait inside the loop (frame limiter, vsync present). */
    public static void idleStart() { idleStart = System.nanoTime(); }

    public static void idleEnd() { if (idleStart != 0) { idleNanos += System.nanoTime() - idleStart; idleStart = 0; } }

    /** Minecraft.renderFrame end: feeds the controller. */
    public static void frameEnd() {
        if (loopStart == 0) return;
        double ms = (System.nanoTime() - loopStart - idleNanos) / 1e6;
        loopStart = 0;
        lastWorkMs = ms;
        update(ms, CrowdLod.lodWanted());
        if (CrowdDiagnostics.on) CrowdDiagnostics.frame(ms);
    }

    /** One loop's work time; {@code crowded}: crowd LOD would apply this frame. Package-private for tests. */
    static void update(double ms, boolean crowded) {
        if (targetFps <= 0) { resetLevel(ms); return; }
        if (!crowded) {
            // The crowd left the view (turning round, a wall): keep the level for a few seconds, so looking
            // back doesn't start again from full detail and climb through seconds of slow frames.
            if (++framesUncrowded >= KEEP_FRAMES) resetLevel(ms);
            return;
        }
        framesUncrowded = 0;
        // A single huge hitch (GC, chunk upload) shouldn't throw the level to the top.
        double clamped = Math.min(ms, smoothedMs * 3 + 5);
        smoothedMs += (clamped - smoothedMs) * SMOOTHING;
        framesAtLevel++;
        double target = 1000.0 / targetFps;
        // Far over budget: step up every few frames; just over: wait longer, so the level settles.
        int upFrames = smoothedMs > target * 2 ? FAST_UP_FRAMES : UP_FRAMES;
        if (smoothedMs > target && level < MAX_LEVEL && framesAtLevel >= upFrames) {
            // Undoing a recent step down: wait longer before trying that level again.
            if (steppedDown && framesAtLevel < downHold) downHold = Math.min(DOWN_HOLD_MAX, downHold * 2);
            steppedDown = false;
            level++;
            framesAtLevel = 0;
        } else if (smoothedMs < target * DOWN_SHARE && level > 0 && framesAtLevel >= downHold) {
            level--;
            framesAtLevel = 0;
            steppedDown = true;
        } else if (steppedDown && framesAtLevel >= downHold) {
            // The step down held: let the next one come sooner again.
            steppedDown = false;
            downHold = Math.max(DOWN_HOLD_MIN, downHold / 2);
        }
    }

    private static void resetLevel(double ms) {
        level = 0;
        smoothedMs = ms;
        framesAtLevel = 0;
        steppedDown = false;
        downHold = DOWN_HOLD_MIN;
        framesUncrowded = 0;
    }

    /** Test only. */
    static void reset() {
        level = 0; smoothedMs = 0; framesAtLevel = 0; downHold = DOWN_HOLD_MIN; steppedDown = false; framesUncrowded = 0;
    }

    private CrowdBudget() {}
}
