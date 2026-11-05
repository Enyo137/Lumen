package org.enyo.lumen.mixin.client;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(value=DefaultChunkRenderer.class,remap=false)
public interface SodiumDrawFlagsAccessor {
    @Accessor("shouldDraw") boolean[] lumen$drawFlags();
}
