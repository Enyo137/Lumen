package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.GeometryHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RenderSetup.class)
public abstract class PbrTextureSourceMixin {
    @WrapOperation(method="prepareTextures", at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/texture/TextureManager;getTexture(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/AbstractTexture;"))
    private AbstractTexture lumen$source(TextureManager manager, Identifier id, Operation<AbstractTexture> original) {
        var texture = original.call(manager,id);
        var lumen = LumenShaderManager.INSTANCE;
        if (lumen != null && GeometryHooks.current() != null) lumen.prepareMaterialTexture(id,texture);
        return texture;
    }
}
