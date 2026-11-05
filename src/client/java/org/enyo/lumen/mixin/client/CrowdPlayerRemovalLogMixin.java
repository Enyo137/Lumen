package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Diagnostic only, no behaviour change: logs when the server removes another player from the
 * client, with their distance. Players vanishing at a fixed distance on a server is the server's
 * entity tracking range, not rendering; this makes that distance visible in latest.log.
 */
@Mixin(ClientLevel.class)
public abstract class CrowdPlayerRemovalLogMixin {
    @Unique private static final Logger LUMEN_LOG = LoggerFactory.getLogger("lumen_players");

    @Inject(method = "removeEntity", at = @At("HEAD"))
    private void lumen$logPlayerRemoval(int id, Entity.RemovalReason reason, CallbackInfo ci) {
        Entity entity = ((ClientLevel) (Object) this).getEntity(id);
        Minecraft minecraft = Minecraft.getInstance();
        if (!(entity instanceof RemotePlayer player) || minecraft.player == null) return;
        double dx = player.getX() - minecraft.player.getX(), dz = player.getZ() - minecraft.player.getZ();
        LUMEN_LOG.info("Server removed player {} at {} blocks horizontal ({} blocks 3D), reason {}",
                player.getGameProfile().name(), String.format(java.util.Locale.ROOT, "%.1f", Math.sqrt(dx * dx + dz * dz)),
                String.format(java.util.Locale.ROOT, "%.1f", player.distanceTo(minecraft.player)), reason);
    }
}
