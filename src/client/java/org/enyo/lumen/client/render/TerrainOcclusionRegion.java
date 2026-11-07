package org.enyo.lumen.client.render;

/** Region-owned result avoids a hash lookup and allocations in the draw loop. */
public interface TerrainOcclusionRegion {
    long lumen$testedEpoch();
    boolean lumen$hidden();
    void lumen$visibility(long epoch,boolean hidden);
}
