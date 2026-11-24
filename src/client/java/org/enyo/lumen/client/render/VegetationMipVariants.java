package org.enyo.lumen.client.render;

import com.mojang.blaze3d.platform.NativeImage;

/** Implemented on SpriteContents: both mip chains of a small-plant sprite, kept so the atlas can switch without a reload. */
public interface VegetationMipVariants {
    /** Lumen's coverage-corrected mips, or vanilla's; null when this sprite has no variants. */
    NativeImage[] lumen$mipVariant(boolean corrected);
    /** Makes the sprite's own mip chain match a variant (the atlas texture is updated separately). */
    void lumen$useMipVariant(boolean corrected);
}
