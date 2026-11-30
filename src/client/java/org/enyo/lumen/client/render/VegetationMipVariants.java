package org.enyo.lumen.client.render;

import com.mojang.blaze3d.platform.NativeImage;

public interface VegetationMipVariants {

    NativeImage[] lumen$mipVariant(boolean corrected);

    void lumen$useMipVariant(boolean corrected);
}
