package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import org.enyo.lumen.client.crowd.CrowdLod;
import org.enyo.lumen.client.crowd.CrowdOcclusion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Crowd LOD and occlusion: before the entity loop, every player's path is planned (full, update,
 * replay or not drawn); in the loop, the visibility test and extraction follow that plan.
 */
@Mixin(LevelExtractor.class)
public class CrowdLodExtractMixin {
    @Inject(method = "extractVisibleEntities", at = @At("HEAD"))
    private void lumenCrowd$begin(Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState output, CallbackInfo ci) {
        CrowdLod.beginExtract(camera);
    }

    /** After Entity.setViewScale (the visibility test depends on it), right before the loop. */
    @Inject(method = "extractVisibleEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"))
    private void lumenCrowd$plan(Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState output, CallbackInfo ci) {
        CrowdOcclusion.prepare((LevelExtractor) (Object) this, camera, frustum, deltaTracker);
    }

    @WrapOperation(method = "extractVisibleEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
    private boolean lumenCrowd$visible(LevelExtractor self, Entity entity, Frustum frustum, double camX, double camY, double camZ,
            Operation<Boolean> original) {
        int planned = CrowdLod.plannedVisible(entity);
        if (planned >= 0) return planned == 1;
        // Players while a crowd plan runs: called directly, as the pre-pass (CrowdOcclusion) already does for
        // players in range. Operation.call boxes the three doubles: ~17 MB/s of garbage with 2,000 players.
        if (CrowdLod.planning() && entity instanceof net.minecraft.client.player.AbstractClientPlayer) return self.isEntityVisible(entity, frustum, camX, camY, camZ);
        return original.call(self, entity, frustum, camX, camY, camZ);
    }

    @WrapOperation(method = "extractVisibleEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private EntityRenderState lumenCrowd$extract(LevelExtractor self, Entity entity, float partialTicks, Operation<EntityRenderState> original) {
        return CrowdLod.extract(entity, partialTicks, (e, pt) -> original.call(self, e, pt));
    }
}
