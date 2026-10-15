package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Registered textures may be lazy, released, or awaiting a resource reload. */
@Mixin(AbstractTexture.class)
public interface AbstractTextureAccessor {
    @Accessor("textureView") GpuTextureView lumen$textureView();
}
