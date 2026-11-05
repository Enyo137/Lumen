package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.PlayerSkinRenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Default and resource-pack skins: the image is only available while it is uploaded. */
@Mixin(ReloadableTexture.class)
public abstract class PlayerSkinTextureMixin {
    @Shadow @Final private Identifier resourceId;

    @Inject(method = "doLoad", at = @At("RETURN"))
    private void lumen$classify(NativeImage image, CallbackInfo ci) {
        if (PlayerSkinRenderType.isSkin(resourceId)) PlayerSkinRenderType.loaded((ReloadableTexture) (Object) this, image);
    }
}
