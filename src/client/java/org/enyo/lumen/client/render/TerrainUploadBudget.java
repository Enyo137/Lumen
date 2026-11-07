package org.enyo.lumen.client.render;

/** Bounds predicted upload work, not total frame time. No clocks or allocations in the task loop. */
public final class TerrainUploadBudget {
    private TerrainUploadBudget() {}
    public static long nanos(long frameNanos) {
        // A slow frame must not grant progressively more upload work (positive feedback).
        return Math.clamp(frameNanos / 8, 500_000L, 2_000_000L);
    }
}
