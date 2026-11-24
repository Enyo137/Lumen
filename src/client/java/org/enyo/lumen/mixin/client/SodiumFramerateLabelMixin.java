package org.enyo.lumen.mixin.client;

import org.enyo.lumen.client.render.FramerateCeiling;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Sodium's Max Framerate caption: "Unlimited" only at the new top value. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.gui.options.control.ControlValueFormatterImpls", remap = false)
public abstract class SodiumFramerateLabelMixin {
    @ModifyConstant(method = "lambda$fpsLimit$0", constant = @Constant(intValue = FramerateCeiling.VANILLA_UNLIMITED))
    private static int lumen$unlimitedLabel(int original) {
        return FramerateCeiling.UNLIMITED;
    }
}
