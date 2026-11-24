package org.enyo.lumen.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.enyo.lumen.client.crowd.CrowdCollisions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Brackets the client's entity ticks and tracks entities added meanwhile (see {@link CrowdCollisions}). */
@Mixin(ClientLevel.class)
public abstract class CrowdCollisionLevelMixin {
    @Inject(method = "tickEntities", at = @At("HEAD"))
    private void lumenCrowd$begin(CallbackInfo ci) {
        CrowdCollisions.begin((ClientLevel) (Object) this);
    }

    @Inject(method = "tickEntities", at = @At("RETURN"))
    private void lumenCrowd$end(CallbackInfo ci) {
        CrowdCollisions.end();
    }

    @Inject(method = "addEntity", at = @At("TAIL"))
    private void lumenCrowd$added(Entity entity, CallbackInfo ci) {
        CrowdCollisions.added((ClientLevel) (Object) this, entity);
    }
}
