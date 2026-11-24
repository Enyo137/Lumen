package org.enyo.lumen.client.dev;

import com.mojang.blaze3d.systems.GpuQueryPool;
import com.mojang.blaze3d.systems.RenderSystem;
import org.enyo.lumen.client.render.VulkanPackRenderer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/**
 * Dev-only GPU time per frame section (-Dlumen.gpuTimings=true): a timestamp opens every section, and
 * the time up to the next timestamp is charged to it. Sections nest: closing one charges the time
 * after it to "<parent> (rest)". Results are read four frames later, so nothing waits on the GPU.
 */
public final class GpuPassTimings {
    public static final boolean ENABLED = Boolean.getBoolean("lumen.gpuTimings");
    private static final int RING = 4, MARKS = 512;

    private static final class Slot {
        GpuQueryPool pool;
        final String[] labels = new String[MARKS];
        int count;
        boolean recorded;
    }

    private static final Slot[] SLOTS = new Slot[RING];
    private static final List<String> STACK = new ArrayList<>();
    private static final Map<String, double[]> SUMS = new LinkedHashMap<>();
    private static int slot, frames, dropped;
    private static boolean inFrame;
    private static double nanosPerTick = -1;

    private GpuPassTimings() { }

    public static void beginFrame() {
        if (!ENABLED || inFrame || !VulkanPackRenderer.isVulkan()) return;
        Slot s = SLOTS[slot];
        if (s == null) {
            s = SLOTS[slot] = new Slot();
            s.pool = RenderSystem.getDevice().createTimestampQueryPool(MARKS);
        }
        if (s.recorded) read(s);
        s.count = 0;
        s.recorded = false;
        STACK.clear();
        inFrame = true;
        push("frame");
    }

    public static void endFrame() {
        if (!inFrame) return;
        write("(end)");
        SLOTS[slot].recorded = true;
        inFrame = false;
        slot = (slot + 1) % RING;
    }

    /** Opens a section; the GPU time until the next section boundary is charged to it. */
    public static void push(String label) {
        if (!inFrame) return;
        String full = STACK.isEmpty() ? label : STACK.getLast() + " > " + label;
        STACK.add(full);
        write(full);
    }

    /** Closes the innermost section; the time after it belongs to its parent. */
    public static void pop() {
        if (!inFrame || STACK.isEmpty()) return;
        STACK.removeLast();
        if (!STACK.isEmpty()) write(STACK.getLast() + " (rest)");
    }

    private static void write(String label) {
        Slot s = SLOTS[slot];
        if (s.count >= MARKS) return;
        RenderSystem.getDevice().createCommandEncoder().writeTimestamp(s.pool, s.count);
        s.labels[s.count++] = label;
    }

    private static void read(Slot s) {
        if (s.count < 2) return;
        OptionalLong[] values = s.pool.getValues(0, s.count);
        for (OptionalLong v : values) if (v.isEmpty()) { dropped++; return; }
        double scale = tickNanos() / 1e6;
        for (int i = 0; i + 1 < s.count; i++) {
            double ms = (values[i + 1].getAsLong() - values[i].getAsLong()) * scale;
            double[] acc = SUMS.computeIfAbsent(s.labels[i], k -> new double[3]);
            acc[0] += ms;
            acc[1]++;
            if (ms > acc[2]) acc[2] = ms;
        }
        double[] total = SUMS.computeIfAbsent("TOTAL frame", k -> new double[3]);
        double frameMs = (values[s.count - 1].getAsLong() - values[0].getAsLong()) * scale;
        total[0] += frameMs;
        total[1]++;
        if (frameMs > total[2]) total[2] = frameMs;
        frames++;
    }

    private static double tickNanos() {
        if (nanosPerTick < 0) {
            nanosPerTick = 1;
            var backend = ((org.enyo.lumen.mixin.client.GpuDeviceAccessor) RenderSystem.getDevice()).lumen$getBackend();
            if (backend instanceof com.mojang.blaze3d.vulkan.VulkanDevice vulkan) {
                try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                    var props = org.lwjgl.vulkan.VkPhysicalDeviceProperties.malloc(stack);
                    org.lwjgl.vulkan.VK10.vkGetPhysicalDeviceProperties(vulkan.vkDevice().getPhysicalDevice(), props);
                    nanosPerTick = props.limits().timestampPeriod();
                }
            }
        }
        return nanosPerTick;
    }

    public static void reset() {
        SUMS.clear();
        frames = 0;
        dropped = 0;
    }

    /** Average GPU ms per frame for each section (sections that ran every frame or only some). */
    public static List<String> report() {
        List<String> lines = new ArrayList<>();
        lines.add(String.format(java.util.Locale.ROOT, "%d frames (%d not ready)", frames, dropped));
        if (frames == 0) return lines;
        SUMS.entrySet().stream()
                .sorted((a, b) -> Double.compare(b.getValue()[0], a.getValue()[0]))
                .filter(e -> e.getValue()[0] / frames >= 0.005)
                .forEach(e -> lines.add(String.format(java.util.Locale.ROOT, "%7.3f ms avg %7.2f ms max  %s", e.getValue()[0] / frames, e.getValue()[2], e.getKey())));
        lines.add("worst passes:");
        SUMS.entrySet().stream().filter(e -> !e.getKey().equals("TOTAL frame"))
                .sorted((a, b) -> Double.compare(b.getValue()[2], a.getValue()[2])).limit(8)
                .forEach(e -> lines.add(String.format(java.util.Locale.ROOT, "%7.2f ms max  %s", e.getValue()[2], e.getKey())));
        return lines;
    }
}
