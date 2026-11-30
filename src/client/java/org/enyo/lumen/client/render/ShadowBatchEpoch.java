package org.enyo.lumen.client.render;

public final class ShadowBatchEpoch {
    private static long revision;
    public static void invalidate(){revision++;}
    public static long revision(){return revision;}
    private ShadowBatchEpoch() {}
}
