package org.enyo.lumen.client.crowd;

public interface CrowdPlayerData {
    Object lumenCrowd$snapshot();
    void lumenCrowd$setSnapshot(Object snapshot);
    Object lumenCrowd$scale();
    void lumenCrowd$setScale(Object instance);

    int lumenCrowd$plan();
    void lumenCrowd$setPlan(int plan);
}
