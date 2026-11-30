package org.enyo.lumen.client.render;

public final class TerrainUploadBudget {
    private TerrainUploadBudget() {}
    public static long nanos(long frameNanos) {

        return Math.clamp(frameNanos / 8, 500_000L, 2_000_000L);
    }
}
