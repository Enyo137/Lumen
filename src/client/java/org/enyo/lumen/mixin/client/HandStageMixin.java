package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.enyo.lumen.client.render.*;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class HandStageMixin {
    @WrapMethod(method = "renderItemInHand")
    private void lumen$scope(CameraRenderState camera, float tick, Matrix4fc modelView, Operation<Void> original) {
        var previous = GeometryHooks.push(GeometryStage.HAND);
        try { original.call(camera, tick, modelView); }
        finally { GeometryHooks.restore(previous); }
    }
    @Inject(method = "render", at = @At("RETURN"))
    private void lumen$finish(CallbackInfo ci) { GeometryHooks.finishFrame(); }
}
