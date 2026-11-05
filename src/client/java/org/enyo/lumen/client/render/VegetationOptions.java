package org.enyo.lumen.client.render;

/** Snapshot used by loading and compilation workers. Changes take effect on resource reload. */
public final class VegetationOptions {
    private VegetationOptions() {}
    public static volatile boolean coverage=true;
    public static volatile boolean packCoverage=true;
    public static volatile int distance=0;
}
