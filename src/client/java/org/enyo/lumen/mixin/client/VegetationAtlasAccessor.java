package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.List;
import net.minecraft.client.renderer.texture.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What TextureAtlas.uploadInitialContents uses to blit sprites; VegetationAtlasSwap repeats it for plant sprites. */
@Mixin(TextureAtlas.class)
public interface VegetationAtlasAccessor {
    @Accessor("sprites") List<TextureAtlasSprite> lumen$atlasSprites();
    @Accessor("width") int lumen$width();
    @Accessor("height") int lumen$height();
    @Accessor("maxMipLevel") int lumen$maxMipLevel();
    @Accessor("mipLevelCount") int lumen$mipLevelCount();
    @Accessor("mipViews") GpuTextureView[] lumen$mipViews();
}
