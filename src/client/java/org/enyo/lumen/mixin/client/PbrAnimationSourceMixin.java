package org.enyo.lumen.mixin.client;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(SpriteContents.class)
public abstract class PbrAnimationSourceMixin {
    @Inject(method="createAnimationState",at=@At("RETURN"))
    private void lumen$source(CallbackInfoReturnable<SpriteContents.AnimationState> ci) {
        org.enyo.lumen.client.render.PbrAnimationClock.register(ci.getReturnValue(),(SpriteContents)(Object)this);
    }
}
