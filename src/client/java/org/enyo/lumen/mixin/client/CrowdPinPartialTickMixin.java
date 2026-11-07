package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.enyo.lumen.client.crowd.CrowdOcclusion;
import org.enyo.lumen.client.dev.CrowdBenchPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Test only: bench players stopped mid-fight are extracted at a fixed partial tick, so walking
 * limbs, swings and hurt tint (which interpolate between ticks) give the same picture every frame.
 */
@Mixin(EntityRenderDispatcher.class)
public class CrowdPinPartialTickMixin {
    @ModifyVariable(method = "extractEntity", at = @At("HEAD"), argsOnly = true)
    private float lumenCrowdTest$pin(float partialTicks, Entity entity) {
        float pinned = CrowdOcclusion.testPartialTick;
        return pinned >= 0f && entity instanceof CrowdBenchPlayer ? pinned : partialTicks;
    }
}
