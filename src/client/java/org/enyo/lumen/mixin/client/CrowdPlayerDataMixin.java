package org.enyo.lumen.mixin.client;

import net.minecraft.client.player.AbstractClientPlayer;
import org.enyo.lumen.client.crowd.CrowdPlayerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Crowd LOD and occlusion state on each client player (see CrowdPlayerData). Render thread only. */
@Mixin(AbstractClientPlayer.class)
public class CrowdPlayerDataMixin implements CrowdPlayerData {
    @Unique private Object lumenCrowd$snapshot, lumenCrowd$scale;
    @Unique private int lumenCrowd$plan = -1;

    @Override public Object lumenCrowd$snapshot() { return lumenCrowd$snapshot; }
    @Override public void lumenCrowd$setSnapshot(Object snapshot) { lumenCrowd$snapshot = snapshot; }
    @Override public Object lumenCrowd$scale() { return lumenCrowd$scale; }
    @Override public void lumenCrowd$setScale(Object instance) { lumenCrowd$scale = instance; }
    @Override public int lumenCrowd$plan() { return lumenCrowd$plan; }
    @Override public void lumenCrowd$setPlan(int plan) { lumenCrowd$plan = plan; }
}
