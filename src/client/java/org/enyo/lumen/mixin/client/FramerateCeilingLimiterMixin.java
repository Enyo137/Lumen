package org.enyo.lumen.mixin.client;

import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.render.FramerateCeiling;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(Minecraft.class)
public abstract class FramerateCeilingLimiterMixin {
    @ModifyConstant(method = "renderFrame", constant = @Constant(intValue = FramerateCeiling.VANILLA_UNLIMITED))
    private int lumen$unlimitedCutoff(int original) {
        return FramerateCeiling.UNLIMITED;
    }
}
