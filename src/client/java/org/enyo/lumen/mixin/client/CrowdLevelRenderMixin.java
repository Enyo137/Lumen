package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.LevelRenderer;
import org.enyo.lumen.client.crowd.InstancedPlayers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Crowd instancing runs only for the world's feature preparation, never for the GUI's (item icons,
 * the inventory player preview), which prepare frames of their own at other points of the frame.
 * On Vulkan, rotating the instance buffers there waits on the frame being recorded and throws.
 */
@Mixin(LevelRenderer.class)
public class CrowdLevelRenderMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void lumenCrowd$enter(CallbackInfo ci) { InstancedPlayers.inLevelRender = true; }

    @Inject(method = "render", at = @At("RETURN"))
    private void lumenCrowd$exit(CallbackInfo ci) { InstancedPlayers.inLevelRender = false; }
}
