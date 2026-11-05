package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.texture.DynamicTexture;
import org.enyo.lumen.client.render.PlayerSkinRenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pixels can be edited in place or replaced; reclassify on the next draw. */
@Mixin(DynamicTexture.class)
public abstract class PlayerSkinDynamicTextureMixin {
    @Inject(method = {"upload", "setPixels"}, at = @At("HEAD"))
    private void lumen$invalidate(CallbackInfo ci) {
        PlayerSkinRenderType.invalidate((DynamicTexture) (Object) this);
    }
}
