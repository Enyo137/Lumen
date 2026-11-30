package org.enyo.lumen.client.crowd;

public final class CrowdBudget {

    static final double[] NEAR = {CrowdLod.NEAR, 12, 10, 8, 8, 6, 6};
    static final int[] FOCUS_INTERVAL = {1, 2, 2, 3, 4, 6, 8};
    static final double[] MID = {CrowdLod.MID, 40, 32, 24, 24, 16, 16};
    static final int[] MID_INTERVAL = {CrowdLod.MID_INTERVAL, 2, 3, 4, 6, 8, 10};
    static final int[] FAR_INTERVAL = {CrowdLod.FAR_INTERVAL, 4, 6, 8, 12, 16, 20};
    public static final int MAX_LEVEL = NEAR.length - 1;

    static final int UP_FRAMES = 12, FAST_UP_FRAMES = 3;

    static final int KEEP_FRAMES = 180;
    private static int framesUncrowded;
    private static final int DOWN_HOLD_MIN = 90, DOWN_HOLD_MAX = 1200;
    private static final double SMOOTHING = 0.15;

    private static final double DOWN_SHARE = 0.85;

    public static int targetFps = Integer.getInteger("lumen.crowd.targetFps", 60);

    static int level;
    private static double smoothedMs;
    private static int framesAtLevel, downHold = DOWN_HOLD_MIN;
    private static boolean steppedDown;
    private static long loopStart, idleNanos, idleStart;
    public static double lastWorkMs;

    public static int level() { return level; }
    public static double smoothedMs() { return smoothedMs; }

    public static void frameStart() {
        loopStart = System.nanoTime();
        idleNanos = 0;
    }

    public static void idleStart() { idleStart = System.nanoTime(); }

    public static void idleEnd() { if (idleStart != 0) { idleNanos += System.nanoTime() - idleStart; idleStart = 0; } }

    public static void frameEnd() {
        if (loopStart == 0) return;
        double ms = (System.nanoTime() - loopStart - idleNanos) / 1e6;
        loopStart = 0;
        lastWorkMs = ms;
        update(ms, CrowdLod.lodWanted());
        if (CrowdDiagnostics.on) CrowdDiagnostics.frame(ms);
    }

    static void update(double ms, boolean crowded) {
        if (targetFps <= 0) { resetLevel(ms); return; }
        if (!crowded) {

            if (++framesUncrowded >= KEEP_FRAMES) resetLevel(ms);
            return;
        }
        framesUncrowded = 0;

        double clamped = Math.min(ms, smoothedMs * 3 + 5);
        smoothedMs += (clamped - smoothedMs) * SMOOTHING;
        framesAtLevel++;
        double target = 1000.0 / targetFps;

        int upFrames = smoothedMs > target * 2 ? FAST_UP_FRAMES : UP_FRAMES;
        if (smoothedMs > target && level < MAX_LEVEL && framesAtLevel >= upFrames) {

            if (steppedDown && framesAtLevel < downHold) downHold = Math.min(DOWN_HOLD_MAX, downHold * 2);
            steppedDown = false;
            level++;
            framesAtLevel = 0;
        } else if (smoothedMs < target * DOWN_SHARE && level > 0 && framesAtLevel >= downHold) {
            level--;
            framesAtLevel = 0;
            steppedDown = true;
        } else if (steppedDown && framesAtLevel >= downHold) {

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

    static void reset() {
        level = 0; smoothedMs = 0; framesAtLevel = 0; downHold = DOWN_HOLD_MIN; steppedDown = false; framesUncrowded = 0;
    }

    private CrowdBudget() {}
}
