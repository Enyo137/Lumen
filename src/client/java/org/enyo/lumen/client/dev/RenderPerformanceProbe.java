package org.enyo.lumen.client.dev;

/** Opt-in counters; accessed only on the render thread and sampled outside render(). */
public final class RenderPerformanceProbe {
    public static final boolean ENABLED=Boolean.getBoolean("lumen.vegetationSmokeTest");
    public static long shadowPreparations,mipChains,preservationBytes;
    private RenderPerformanceProbe() {}
}
