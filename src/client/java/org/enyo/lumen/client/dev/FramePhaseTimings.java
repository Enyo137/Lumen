package org.enyo.lumen.client.dev;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dev-only CPU wall time of the steps of {@code Minecraft.renderFrame} that can wait on the GPU or the
 * presentation engine (-Dlumen.gpuTimings=true): swapchain acquire, recording the frame, the queue
 * submit and the present. Averages per frame over the last {@link #reset()}.
 */
public final class FramePhaseTimings {
    public static final boolean ENABLED = GpuPassTimings.ENABLED;
    public static final int ACQUIRE = 0, RENDER = 1, SUBMIT = 2, PRESENT = 3, INPUT = 4;
    private static final String[] NAMES = {"acquire", "record frame", "submit", "present", "instant input"};
    private static final long[] SUMS = new long[NAMES.length], MAX = new long[NAMES.length];
    private static long frames;

    private FramePhaseTimings() { }

    public static void add(int phase, long nanos) {
        SUMS[phase] += nanos;
        if (nanos > MAX[phase]) MAX[phase] = nanos;
        if (phase == PRESENT) frames++;
    }

    public static void reset() {
        java.util.Arrays.fill(SUMS, 0);
        java.util.Arrays.fill(MAX, 0);
        frames = 0;
    }

    public static List<String> report() {
        List<String> lines = new ArrayList<>();
        if (frames == 0) return lines;
        for (int i = 0; i < NAMES.length; i++) {
            lines.add(String.format(Locale.ROOT, "%7.3f ms avg %7.2f ms max  %s", SUMS[i] / 1e6 / frames, MAX[i] / 1e6, NAMES[i]));
        }
        return lines;
    }
}
