package org.enyo.lumen.client.dev;

import java.util.Arrays;

/** Wall-clock duration of Minecraft.renderFrame, render thread only. */
public final class CrowdFrameTimer {
    private static long[] samples = new long[0];
    private static int count;
    private static boolean recording;
    private static long started;

    public static void start() { started = System.nanoTime(); }

    public static void end() {
        if (!recording) return;
        if (count == samples.length) samples = Arrays.copyOf(samples, Math.max(256, count * 2));
        samples[count++] = System.nanoTime() - started;
    }

    public static void begin() { count = 0; recording = true; }

    /** Returns {frames, mean ms, median ms, p95 ms}. */
    public static double[] finish() {
        recording = false;
        long[] s = Arrays.copyOf(samples, count);
        Arrays.sort(s);
        double sum = 0;
        for (long v : s) sum += v;
        if (s.length == 0) return new double[]{0, 0, 0, 0};
        return new double[]{s.length, sum / s.length / 1e6, s[s.length / 2] / 1e6, s[(int) (s.length * .95)] / 1e6};
    }

    private CrowdFrameTimer() {}
}
