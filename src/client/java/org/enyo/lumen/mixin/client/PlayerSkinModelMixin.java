package org.enyo.lumen.mixin.client;

import java.util.function.Function;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.PlayerSkinRenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(PlayerModel.class)
public abstract class PlayerSkinModelMixin {
    // The function is evaluated per draw, so pack activation after construction is still honoured.
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/HumanoidModel;<init>(Lnet/minecraft/client/model/geom/ModelPart;Ljava/util/function/Function;)V"))
    private static Function<Identifier, RenderType> lumen$skinRenderType(Function<Identifier, RenderType> original) {
        return PlayerSkinRenderType::get;
    }
}
