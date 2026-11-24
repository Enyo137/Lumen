package org.enyo.lumen.client.render;

public final class ParticleOptions {
    public static final String DISTANCE_SETTING = "particleRenderDistance";
    public static final int MAX_DISTANCE = 256;
    public static final boolean OPTIMIZE = !Boolean.getBoolean("lumen.particles.disableOptimizations");
    private static volatile int distance;

    private ParticleOptions() { }

    public static void setDistance(int blocks) { distance = Math.clamp(blocks, 0, MAX_DISTANCE); }
    public static int distance() { return distance; }

    public static boolean withinDistance(int blocks, double x, double y, double z) {
        return blocks == 0 || x * x + y * y + z * z <= blocks * blocks;
    }
}
