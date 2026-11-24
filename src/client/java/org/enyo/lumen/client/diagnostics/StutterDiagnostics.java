package org.enyo.lumen.client.diagnostics;

import com.sun.management.GarbageCollectionNotificationInfo;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.management.NotificationEmitter;
import javax.management.openmbean.CompositeData;
import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.dev.FramePhaseTimings;

/**
 * Logs really bad stutters during play (one game-loop iteration over {@code stutterLogMs}, default
 * 50 ms) with where the time went and the likely reason, so a latest.log from any machine says why
 * the game hitched: a garbage-collection pause, slow client ticks, chunk packets, shader/pipeline
 * compiles, building the frame, waiting on the GPU/driver, or time the game wasn't running at all.
 *
 * Costs a few {@link System#nanoTime()} calls per frame and allocates nothing until a stutter.
 * A stutter is explained a moment later, once the JVM has reported any GC pause inside it.
 */
public final class StutterDiagnostics {
    public static final int PACKETS = 0, TASKS = 1, TICKS = 2, PREPARE = 3, RECORD = 4, SUBMIT = 5, PRESENT = 6, ACQUIRE = 7, LIMITER = 8, INSTANT_INPUT = 9;
    private static final int PHASES = 10;
    private static final String[] NAMES = {"server packets", "scheduled tasks", "client ticks", "frame setup", "drawing the frame (CPU)",
            "GPU submit", "GPU present", "swapchain acquire", "FPS limiter", "instant input"};

    /** Loops at least this long are logged; 0 turns logging off (lumen.properties stutterLogMs). */
    public static long thresholdNanos = 50_000_000L;
    private static final long REPORT_DELAY_NANOS = 300_000_000L, MIN_GAP_NANOS = 2_000_000_000L, QUIET_AFTER_JOIN_NANOS = 10_000_000_000L;

    private static final long[] phaseStart = new long[PHASES], phaseSum = new long[PHASES];
    private static long loopStart, ticksThisLoop, chunksThisLoop, pipelinesThisLoop, pipelineNanosThisLoop, pipelineStart;
    private static Object lastLevel;
    private static long levelSince;
    private static Thread renderThread;

    private record Stutter(long start, long end, long[] phases, long ticks, long chunks, long pipelines, long pipelineNanos,
                           boolean focused, boolean singleplayer, double serverTickMs, long gcMillis) {}
    private static final List<Stutter> PENDING = new ArrayList<>();
    private static long lastReport, suppressed;

    // GC pauses reported by the JVM: {start, end} in nanoTime, plus name/cause/heap, kept in a small ring.
    private static final int GC_RING = 32;
    private static final long[] gcStart = new long[GC_RING], gcEnd = new long[GC_RING];
    private static final String[] gcName = new String[GC_RING], gcCause = new String[GC_RING];
    private static final long[] gcHeapAfter = new long[GC_RING];
    private static int gcNext;
    private static long nanosAtJvmStart;
    private static boolean gcListening;
    private static final List<GarbageCollectorMXBean> PAUSE_COLLECTORS = new ArrayList<>();
    private static long gcMillisAtLoopStart;

    /** Total pause time so far (JVM counters, millisecond resolution): the reliable way to tell a GC pause hit this loop. */
    private static long gcMillis() {
        long total = 0;
        for (int i = 0; i < PAUSE_COLLECTORS.size(); i++) total += Math.max(0, PAUSE_COLLECTORS.get(i).getCollectionTime());
        return total;
    }

    private StutterDiagnostics() { }

    public static boolean enabled() { return thresholdNanos > 0; }

    // ---- per-loop timing (render thread) ----

    public static void loopStart() {
        if (!enabled()) return;
        if (renderThread == null) { renderThread = Thread.currentThread(); listenForGc(); }
        loopStart = System.nanoTime();
        java.util.Arrays.fill(phaseSum, 0);
        ticksThisLoop = chunksThisLoop = pipelinesThisLoop = pipelineNanosThisLoop = 0;
        gcMillisAtLoopStart = gcMillis();
        if (!PENDING.isEmpty()) reportPending(loopStart, false);
    }

    public static void begin(int phase) { if (enabled()) phaseStart[phase] = System.nanoTime(); }

    public static void end(int phase) {
        if (!enabled()) return;
        long nanos = System.nanoTime() - phaseStart[phase];
        phaseSum[phase] += nanos;
        if (phase == TICKS) ticksThisLoop++;
        if (FramePhaseTimings.ENABLED) {
            switch (phase) {
                case ACQUIRE -> FramePhaseTimings.add(FramePhaseTimings.ACQUIRE, nanos);
                case RECORD -> FramePhaseTimings.add(FramePhaseTimings.RENDER, nanos);
                case SUBMIT -> FramePhaseTimings.add(FramePhaseTimings.SUBMIT, nanos);
                case PRESENT -> FramePhaseTimings.add(FramePhaseTimings.PRESENT, nanos);
                case INSTANT_INPUT -> FramePhaseTimings.add(FramePhaseTimings.INPUT, nanos);
                default -> { }
            }
        }
    }

    public static void chunkReceived() {
        if (enabled() && Thread.currentThread() == renderThread) chunksThisLoop++;
    }

    public static void pipelineCompileStart() {
        if (enabled() && Thread.currentThread() == renderThread) pipelineStart = System.nanoTime();
    }

    public static void pipelineCompileEnd() {
        if (!enabled() || Thread.currentThread() != renderThread || pipelineStart == 0) return;
        pipelinesThisLoop++;
        pipelineNanosThisLoop += System.nanoTime() - pipelineStart;
        pipelineStart = 0;
    }

    public static void loopEnd(Minecraft mc) {
        if (!enabled() || loopStart == 0) return;
        long now = System.nanoTime();
        if (mc.level != lastLevel) { lastLevel = mc.level; levelSince = now; }
        if (now - loopStart < thresholdNanos) return;
        // Loading screens, menus without a world and the first seconds in a world are expected to hitch.
        if (mc.level == null || mc.player == null || mc.gui.overlay() != null || now - levelSince < QUIET_AFTER_JOIN_NANOS) return;
        if (PENDING.size() >= 16) { suppressed++; return; }
        var server = mc.getSingleplayerServer();
        PENDING.add(new Stutter(loopStart, now, phaseSum.clone(), ticksThisLoop, chunksThisLoop, pipelinesThisLoop, pipelineNanosThisLoop,
                mc.isWindowActive(), server != null, server == null ? 0 : server.getAverageTickTimeNanos() / 1e6, gcMillis() - gcMillisAtLoopStart));
    }

    // ---- explaining ----

    private static void reportPending(long now, boolean all) {
        for (int i = 0; i < PENDING.size(); ) {
            Stutter s = PENDING.get(i);
            if (!all && now - s.end < REPORT_DELAY_NANOS) { i++; continue; }
            PENDING.remove(i);
            if (lastReport != 0 && s.end - lastReport < MIN_GAP_NANOS) { suppressed++; continue; }
            lastReport = s.end;
            LumenClient.LOGGER.warn(explain(s));
        }
    }

    static String explain(Stutter s) {
        double total = (s.end - s.start) / 1e6;
        // GC pauses that overlap this loop.
        // Pause time from the JVM counters; name, cause and heap from the closest reported collection.
        double gcMs = Math.min(s.gcMillis, total);
        String gcWhat = "collector not reported";
        long heapAfter = 0, best = Long.MAX_VALUE;
        synchronized (StutterDiagnostics.class) {
            for (int i = 0; i < GC_RING; i++) {
                if (gcName[i] == null) continue;
                long distance = Math.abs(gcStart[i] - (s.start + s.end) / 2);
                if (distance < best && distance < 2_000_000_000L) {
                    best = distance;
                    gcWhat = gcName[i] + ", " + gcCause[i];
                    heapAfter = gcHeapAfter[i];
                }
            }
        }
        double[] ms = new double[PHASES];
        double measured = 0;
        for (int i = 0; i < PHASES; i++) { ms[i] = s.phases[i] / 1e6; measured += ms[i]; }
        double pipelineMs = s.pipelineNanos / 1e6;
        // GC pauses stop every thread, so they sit inside whatever phase was running: take them out of it.
        double unaccounted = Math.max(0, total - measured);

        StringBuilder out = new StringBuilder(160);
        out.append(String.format(Locale.ROOT, "[Lumen] Stutter: %.0f ms frame. ", total));
        List<String> why = new ArrayList<>(3);
        if (gcMs >= total * 0.3) {
            long max = Runtime.getRuntime().maxMemory();
            String heap = heapAfter == 0 ? "heap use not reported" : String.format(Locale.ROOT, "%.1f/%.1f GB in use after it", heapAfter / 1073741824.0, max / 1073741824.0);
            String advice = heapAfter > max * 0.85 ? "memory is nearly full: give Minecraft more RAM or lower render distance"
                    : gcWhat != null && gcWhat.toLowerCase(Locale.ROOT).contains("full") ? "a full collection: usually too little RAM or a memory leak"
                    : s.singleplayer ? "lots of short-lived objects, mostly from loading/generating chunks; pre-generating the world helps"
                    : "lots of short-lived objects, mostly from loading chunks or mods";
            why.add(String.format(Locale.ROOT, "Java garbage collection paused the game for %.0f ms (%s; %s) - %s", gcMs, gcWhat, heap, advice));
        }
        if (s.pipelines > 0 && pipelineMs >= total * 0.2) {
            why.add(String.format(Locale.ROOT, "%d shader pipeline%s compiled for %.0f ms (first time an effect is drawn; goes away once compiled)",
                    s.pipelines, s.pipelines == 1 ? " was" : "s were", pipelineMs));
        }
        double gpuWait = ms[SUBMIT] + ms[PRESENT] + ms[ACQUIRE];
        if (gpuWait - gcMs >= total * 0.3) {
            why.add(String.format(Locale.ROOT, "waiting %.0f ms for the GPU or driver - the GPU was busy: another program using it, a GPU too slow for these settings, or the desktop compositor (fullscreen helps)", gpuWait));
        }
        if (ms[TICKS] - gcMs >= total * 0.3) {
            why.add(String.format(Locale.ROOT, "client ticks took %.0f ms%s (entities, particles, block updates, mods)", ms[TICKS],
                    s.ticks > 1 ? " for " + s.ticks + " ticks (catching up after an earlier pause)" : ""));
        }
        if (ms[PACKETS] - gcMs >= total * 0.3) {
            why.add(String.format(Locale.ROOT, "handling packets from the server took %.0f ms%s", ms[PACKETS],
                    s.chunks > 0 ? " (" + s.chunks + " chunks arrived)" : ""));
        }
        if (ms[TASKS] - gcMs >= total * 0.3) why.add(String.format(Locale.ROOT, "scheduled tasks took %.0f ms (work mods or the game queued for the main thread)", ms[TASKS]));
        if (ms[RECORD] + ms[PREPARE] - gcMs - pipelineMs >= total * 0.3) {
            why.add(String.format(Locale.ROOT, "preparing and drawing the frame took %.0f ms on the CPU (many entities/block entities, or a heavy mod or shader pack)", ms[RECORD] + ms[PREPARE]));
        }
        if (unaccounted - gcMs >= total * 0.3) {
            why.add(String.format(Locale.ROOT, "%.0f ms where the game wasn't running its own work - Windows or another program held it up (CPU busy, power saving, antivirus, alt-tab)%s",
                    unaccounted, s.focused ? "" : "; the game window wasn't focused"));
        }
        if (why.isEmpty()) why.add("no single cause; see the breakdown");
        out.append("Likely cause: ").append(String.join("; also ", why)).append('.');
        if (s.singleplayer && s.serverTickMs > 40) out.append(String.format(Locale.ROOT, " The built-in server is also lagging (%.0f ms per tick), which competes for the CPU.", s.serverTickMs));
        // Breakdown, largest first.
        out.append(" Breakdown:");
        Integer[] order = new Integer[PHASES];
        for (int i = 0; i < PHASES; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Double.compare(ms[b], ms[a]));
        for (int i : order) if (ms[i] >= 1) out.append(String.format(Locale.ROOT, " %s %.1f ms,", NAMES[i], ms[i]));
        if (gcMs >= 1) out.append(String.format(Locale.ROOT, " (GC pause %.1f ms inside those),", gcMs));
        if (unaccounted >= 1) out.append(String.format(Locale.ROOT, " outside the game's work %.1f ms,", unaccounted));
        out.setLength(out.length() - 1);
        if (suppressed > 0) { out.append(String.format(Locale.ROOT, " (%d more stutter%s since the last report not logged.)", suppressed, suppressed == 1 ? "" : "s")); suppressed = 0; }
        return out.toString();
    }

    // ---- GC pauses from the JVM ----

    private static void listenForGc() {
        if (gcListening) return;
        gcListening = true;
        nanosAtJvmStart = System.nanoTime() - ManagementFactory.getRuntimeMXBean().getUptime() * 1_000_000L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            String name = bean.getName();
            // Concurrent collectors' "cycles" run alongside the game; only their pauses stop it.
            if (name.contains("Concurrent") || name.contains("Cycles")) continue;
            PAUSE_COLLECTORS.add(bean);
            if (!(bean instanceof NotificationEmitter emitter)) continue;
            emitter.addNotificationListener((notification, handback) -> {
                if (!GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(notification.getType())) return;
                var info = GarbageCollectionNotificationInfo.from((CompositeData) notification.getUserData());
                var gc = info.getGcInfo();
                long heap = 0;
                for (MemoryUsage u : gc.getMemoryUsageAfterGc().values()) heap += u.getUsed();
                synchronized (StutterDiagnostics.class) {
                    int i = gcNext;
                    gcNext = (gcNext + 1) % GC_RING;
                    gcStart[i] = nanosAtJvmStart + gc.getStartTime() * 1_000_000L;
                    // getEndTime has millisecond resolution; a pause that rounds to 0 still overlaps by its duration.
                    gcEnd[i] = gcStart[i] + Math.max(1, gc.getDuration()) * 1_000_000L;
                    gcName[i] = info.getGcName();
                    gcCause[i] = info.getGcCause();
                    gcHeapAfter[i] = heap;
                }
            }, null, null);
        }
    }
}
