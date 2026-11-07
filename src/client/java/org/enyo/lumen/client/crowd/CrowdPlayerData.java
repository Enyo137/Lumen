package org.enyo.lumen.client.crowd;

/**
 * Per-player crowd state kept on the player itself (CrowdPlayerDataMixin), so the per-frame
 * passes over thousands of players don't go through hash maps: the crowd LOD snapshot, and the
 * player's SCALE attribute instance (AttributeMap never replaces an instance once it exists).
 */
public interface CrowdPlayerData {
    Object lumenCrowd$snapshot();
    void lumenCrowd$setSnapshot(Object snapshot);
    Object lumenCrowd$scale();
    void lumenCrowd$setScale(Object instance);
    /** This frame's plan, stamped with the frame number (see CrowdLod.plan). */
    int lumenCrowd$plan();
    void lumenCrowd$setPlan(int plan);
}
