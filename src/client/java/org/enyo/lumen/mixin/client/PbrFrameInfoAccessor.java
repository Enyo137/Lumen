package org.enyo.lumen.mixin.client;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(targets="net.minecraft.client.renderer.texture.SpriteContents$FrameInfo")
public interface PbrFrameInfoAccessor {
    @Accessor("index") int lumen$index();
    @Accessor("time") int lumen$time();
}
