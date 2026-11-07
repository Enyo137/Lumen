package org.enyo.lumen.mixin.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import org.enyo.lumen.client.crowd.NearbyPlayers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Client spawner ticks: the "player in range" test through {@link NearbyPlayers} (same answer, no loop over every player). */
@Mixin(BaseSpawner.class)
public class CrowdSpawnerMixin {
    @Shadow private int requiredPlayerRange;

    @Inject(method = "isNearPlayer", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$nearPlayer(Level level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!level.isClientSide()) return;
        int near = NearbyPlayers.query(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, requiredPlayerRange);
        if (near >= 0) cir.setReturnValue(near == 1);
    }
}
