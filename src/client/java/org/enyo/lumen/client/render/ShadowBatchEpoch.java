package org.enyo.lumen.client.render;

/** Render-thread invalidations from Sodium regions, including mesh/sort changes and deletion. */
public final class ShadowBatchEpoch {
    private static long revision;
    public static void invalidate(){revision++;}
    public static long revision(){return revision;}
    private ShadowBatchEpoch() {}
}
