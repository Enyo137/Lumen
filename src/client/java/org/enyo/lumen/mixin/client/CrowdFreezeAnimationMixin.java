package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.enyo.lumen.client.dev.CrowdBenchPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test only: removes frame-to-frame partial-tick variation so two frames can be compared pixel for pixel. */
@Mixin(AvatarRenderer.class)
public class CrowdFreezeAnimationMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
    private void lumenCrowdTest$freeze(Avatar entity, AvatarRenderState state, float partialTicks, CallbackInfo ci) {
        if (CrowdBenchPlayer.frozen && entity instanceof CrowdBenchPlayer) state.ageInTicks = 1000.0F + entity.getId() % 97; // tickCount still advances outside tick()
    }
}
