package org.enyo.lumen.client.crowd;

import org.jspecify.annotations.Nullable;

public interface FrameHolder {
    InstancedPlayers.@Nullable Frame lumenCrowd$instances();
    void lumenCrowd$setInstances(InstancedPlayers.@Nullable Frame frame);
}
