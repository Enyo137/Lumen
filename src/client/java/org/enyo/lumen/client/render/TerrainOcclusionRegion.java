package org.enyo.lumen.client.render;

public interface TerrainOcclusionRegion {
    long lumen$testedEpoch();
    boolean lumen$hidden();
    void lumen$visibility(long epoch,boolean hidden);
}
