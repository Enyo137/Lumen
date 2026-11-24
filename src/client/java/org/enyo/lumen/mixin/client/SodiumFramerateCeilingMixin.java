package org.enyo.lumen.mixin.client;

import org.enyo.lumen.client.render.FramerateCeiling;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Sodium's Video Settings "Max Framerate" slider range. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gui.SodiumConfigBuilder", remap = false)
public abstract class SodiumFramerateCeilingMixin {
    @ModifyConstant(method = "buildGeneralPage", constant = @Constant(intValue = FramerateCeiling.VANILLA_UNLIMITED))
    private int lumen$sliderMax(int original) {
        return FramerateCeiling.UNLIMITED;
    }
}
