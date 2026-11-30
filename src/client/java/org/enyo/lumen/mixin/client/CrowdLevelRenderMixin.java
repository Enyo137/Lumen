package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.LevelRenderer;
import org.enyo.lumen.client.crowd.InstancedPlayers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class CrowdLevelRenderMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void lumenCrowd$enter(CallbackInfo ci) { InstancedPlayers.inLevelRender = true; }

    @Inject(method = "render", at = @At("RETURN"))
    private void lumenCrowd$exit(CallbackInfo ci) { InstancedPlayers.inLevelRender = false; }
}
