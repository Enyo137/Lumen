package org.enyo.lumen.client.crowd;

import org.jspecify.annotations.Nullable;

/** Implemented on FeatureRenderDispatcher.PreparedFrame. */
public interface FrameHolder {
    InstancedPlayers.@Nullable Frame lumenCrowd$instances();
    void lumenCrowd$setInstances(InstancedPlayers.@Nullable Frame frame);
}
