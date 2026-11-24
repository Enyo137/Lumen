package org.enyo.lumen.mixin.client;

import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = SectionRenderDataUnsafe.class, remap = false)
public abstract class SodiumSectionAlignmentMixin {
    @ModifyArg(method = "allocateHeap", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/system/MemoryUtil;nmemAlignedAlloc(JJ)J"), index = 0)
    private static long lumen$alignSectionSlab(long alignment) {
        // Align the base while keeping Sodium's dense 48-byte record stride.
        return Math.max(alignment, 64L);
    }
}
