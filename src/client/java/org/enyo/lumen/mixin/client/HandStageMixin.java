package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.enyo.lumen.client.render.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class HandStageMixin {
    @WrapMethod(method = "renderItemInHand")
    private void lumen$scope(CameraRenderState camera, PlayerRenderState player, GpuTextureView depth, Operation<Void> original) {
        var previous = GeometryHooks.push(GeometryStage.HAND);
        try { original.call(camera, player, depth); }
        finally { GeometryHooks.restore(previous); }
    }
    @Inject(method = "render", at = @At("RETURN"))
    private void lumen$finish(CallbackInfo ci) { GeometryHooks.finishFrame(); }
}
