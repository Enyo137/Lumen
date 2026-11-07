package org.enyo.lumen.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.enyo.lumen.client.crowd.NearbyPlayers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Brackets the client's block-entity ticks, during which players don't move (see {@link NearbyPlayers}). */
@Mixin(Level.class)
public class CrowdBlockEntityTickMixin {
    @Inject(method = "tickBlockEntities", at = @At("HEAD"))
    private void lumenCrowd$begin(CallbackInfo ci) {
        if ((Object) this instanceof ClientLevel level) NearbyPlayers.beginBlockEntities(level.players());
    }

    @Inject(method = "tickBlockEntities", at = @At("RETURN"))
    private void lumenCrowd$end(CallbackInfo ci) {
        if ((Object) this instanceof ClientLevel) NearbyPlayers.endBlockEntities();
    }
}
