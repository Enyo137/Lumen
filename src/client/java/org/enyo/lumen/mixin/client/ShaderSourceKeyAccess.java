package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.renderer.ShaderManager$ShaderSourceKey")
public interface ShaderSourceKeyAccess {
    @Accessor("id") Identifier lumen$id();
    @Accessor("type") ShaderType lumen$type();
}
