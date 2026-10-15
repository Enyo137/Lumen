package org.enyo.lumen.mixin.client;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(value = SodiumWorldRenderer.class, remap = false)
public interface SodiumShadowAccessor {
    @Accessor("renderSectionManager") RenderSectionManager lumen$sections();
    @Accessor("uniformBufferManager") UniformBufferManager lumen$uniforms();
}
