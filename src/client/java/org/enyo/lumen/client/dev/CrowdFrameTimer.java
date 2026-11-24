package org.enyo.lumen.client.dev;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Wall-clock durations on the render thread: {@code Minecraft.renderFrame} (rendering only) and
 * {@code Minecraft.runTick} (one whole loop iteration: packets, client ticks and the frame, which is
 * what the FPS counter sees). The slowest loops are kept with a breakdown (before the frame, i.e.
 * packets and ticks; the frame; GC time inside the loop) to tell hitches apart.
 */
public final class CrowdFrameTimer {
    private static final class Series {
        long[] samples = new long[0];
        int count;
        long started;

        void end(long now) {
            if (count == samples.length) samples = Arrays.copyOf(samples, Math.max(256, count * 2));
            samples[count++] = now - started;
        }

        /** {frames, mean ms, median ms, p95 ms, p99 ms, max ms, frames over 50 ms}. */
        double[] stats() {
            long[] s = Arrays.copyOf(samples, count);
            Arrays.sort(s);
            if (s.length == 0) return new double[7];
            double sum = 0;
            int slow = 0;
            for (long v : s) { sum += v; if (v > 50_000_000L) slow++; }
            return new double[]{s.length, sum / s.length / 1e6, s[s.length / 2] / 1e6, s[(int) (s.length * .95)] / 1e6,
                    s[(int) (s.length * .99)] / 1e6, s[s.length - 1] / 1e6, slow};
        }
    }

    /** One slow loop: total, before the frame (packets, ticks), the frame, GC, all in ms. */
    public record Slow(double total, double beforeFrame, double frame, long gcMs) {}

    private static final Series FRAME = new Series(), LOOP = new Series();
    private static final List<GarbageCollectorMXBean> GCS = ManagementFactory.getGarbageCollectorMXBeans();
    private static final List<Slow> SLOWEST = new ArrayList<>();
    private static final long SLOW_NANOS = Long.getLong("lumen.real.slowMs", 40) * 1_000_000L;
    private static boolean recording;
    /** -Dlumen.real.jfr: each slow loop becomes a JFR event, so its samples can be picked out afterwards. */
    private static final boolean MARK_SLOW = System.getProperty("lumen.real.jfr") != null;
    private static long loopStartEpochNanos;
    private static long epochNanos() { java.time.Instant i = java.time.Instant.now(); return i.getEpochSecond() * 1_000_000_000L + i.getNano(); }

    @jdk.jfr.Name("lumen.SlowLoop") @jdk.jfr.Label("Slow game loop")
    static final class SlowLoopEvent extends jdk.jfr.Event { long loopStartEpochNanos; double loopMillis; }
    private static long frameStarted, frameNanos, gcAtLoopStart;

    private static long gcMillis() {
        long total = 0;
        for (GarbageCollectorMXBean gc : GCS) total += Math.max(0, gc.getCollectionTime());
        return total;
    }

    public static void start() { FRAME.started = frameStarted = System.nanoTime(); }
    public static void end() {
        long now = System.nanoTime();
        frameNanos = now - frameStarted;
        if (recording) FRAME.end(now);
    }
    public static void loopStart() {
        LOOP.started = System.nanoTime();
        frameNanos = 0;
        if (recording) gcAtLoopStart = gcMillis();
        if (MARK_SLOW) loopStartEpochNanos = epochNanos();
    }
    public static void loopEnd() {
        if (!recording) return;
        long now = System.nanoTime();
        LOOP.end(now);
        long total = now - LOOP.started;
        if (total > SLOW_NANOS) {
            if (MARK_SLOW) { SlowLoopEvent e = new SlowLoopEvent(); e.loopStartEpochNanos = loopStartEpochNanos; e.loopMillis = total / 1e6; e.commit(); }
            SLOWEST.add(new Slow(total / 1e6, (total - frameNanos) / 1e6, frameNanos / 1e6, gcMillis() - gcAtLoopStart));
            SLOWEST.sort((a, b) -> Double.compare(b.total(), a.total()));
            if (SLOWEST.size() > 6) SLOWEST.remove(SLOWEST.size() - 1);
        }
    }

    public static void begin() { FRAME.count = 0; LOOP.count = 0; SLOWEST.clear(); recording = true; }

    /** Returns renderFrame stats {frames, mean, median, p95, p99, max, frames over 50 ms}. */
    public static double[] finish() {
        recording = false;
        return FRAME.stats();
    }

    /** The whole-loop stats of the last recording, same layout as {@link #finish()}. */
    public static double[] loop() { return LOOP.stats(); }

    /** The slowest loops (over -Dlumen.real.slowMs, default 40 ms) of the last recording, slowest first. */
    public static String slowest() {
        StringBuilder out = new StringBuilder();
        for (Slow s : SLOWEST) {
            out.append(String.format(java.util.Locale.ROOT, "[%.1f = ticks %.1f + frame %.1f, gc %d] ", s.total(), s.beforeFrame(), s.frame(), s.gcMs()));
        }
        return out.toString();
    }

    private CrowdFrameTimer() {}
}
