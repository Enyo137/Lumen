package org.enyo.lumen.mixin.client;

import java.util.List;
import net.minecraft.client.renderer.texture.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TextureAtlas.class)
public interface PbrAtlasAccessor {
    @Accessor("sprites") List<TextureAtlasSprite> lumen$sprites();
}
