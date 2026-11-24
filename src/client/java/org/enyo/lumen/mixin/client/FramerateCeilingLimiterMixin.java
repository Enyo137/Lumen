package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.render.FramerateCeiling;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** The frame limiter skips limiting only at the new "Unlimited" value, so 260..500 FPS really apply. */
@Mixin(Minecraft.class)
public abstract class FramerateCeilingLimiterMixin {
    @ModifyConstant(method = "renderFrame", constant = @Constant(intValue = FramerateCeiling.VANILLA_UNLIMITED))
    private int lumen$unlimitedCutoff(int original) {
        return FramerateCeiling.UNLIMITED;
    }
}
