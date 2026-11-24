package org.enyo.lumen.mixin.client;

import net.minecraft.client.Options;
import org.enyo.lumen.client.render.FramerateCeiling;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Slice;

/** Vanilla Max Framerate option: slider range, saved-value range and "Unlimited" label. */
@Mixin(Options.class)
public abstract class FramerateCeilingOptionsMixin {
    @ModifyConstant(method = "<init>",
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=options.framerateLimit"),
                    to = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;framerateLimit:Lnet/minecraft/client/OptionInstance;", opcode = Opcodes.PUTFIELD)),
            constant = @Constant(intValue = 26))
    private int lumen$sliderSteps(int original) {
        return FramerateCeiling.SLIDER_STEPS;
    }

    @ModifyConstant(method = "<init>",
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=options.framerateLimit"),
                    to = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;framerateLimit:Lnet/minecraft/client/OptionInstance;", opcode = Opcodes.PUTFIELD)),
            constant = @Constant(intValue = FramerateCeiling.VANILLA_UNLIMITED))
    private int lumen$savedRange(int original) {
        return FramerateCeiling.UNLIMITED;
    }

    /** The slider caption: shows "Unlimited" only at the new top value. */
    @ModifyConstant(method = "lambda$new$4", constant = @Constant(intValue = FramerateCeiling.VANILLA_UNLIMITED))
    private static int lumen$unlimitedLabel(int original) {
        return FramerateCeiling.UNLIMITED;
    }
}
