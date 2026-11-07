package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.enyo.lumen.client.LumenShaderManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private RenderTarget mainRenderTarget;
    @Unique private Matrix4f lumen$originalProjection;
    @Inject(method="render",at=@At("HEAD"))
    private void lumen$measureFrame(CallbackInfo ci){org.enyo.lumen.client.dev.ContainerFrameTimings.begin();}
    @Inject(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/gui/render/GuiRenderer;render()V"))
    private void lumen$measureGui(CallbackInfo ci){org.enyo.lumen.client.dev.ContainerFrameTimings.gui();}
    @Inject(method="render",at=@At("RETURN"))
    private void lumen$measureFinish(CallbackInfo ci){
        org.enyo.lumen.client.dev.ContainerFrameTimings.end();
        if(minecraft.gui.screen() instanceof org.enyo.lumen.client.gui.ShaderLoadingScreen screen)screen.frameRendered();
    }
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/GameRenderer;renderLevel()V"))
    private void lumen$loadingBackground(GameRenderer renderer,com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        if(!(minecraft.gui.screen() instanceof org.enyo.lumen.client.gui.ShaderLoadingScreen))original.call(renderer);
    }
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void lumen$beginWorld(CallbackInfo ci) {
        if(org.enyo.lumen.client.render.TerrainOptions.OCCLUSION)org.enyo.lumen.client.render.TerrainOcclusion.beginFrame();
        var state=((GameRenderer)(Object)this).gameRenderState();
        if (LumenShaderManager.INSTANCE != null) lumen$originalProjection = LumenShaderManager.INSTANCE.beginWorld(
                mainRenderTarget, minecraft, state, state.levelRenderState.worldPartialTicks);
    }
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setProjectionMatrix(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lcom/mojang/blaze3d/ProjectionType;)V", ordinal = 0, shift = At.Shift.AFTER))
    private void lumen$prepareWorld(CallbackInfo ci, @com.llamalad7.mixinextras.sugar.Local Matrix4f projectionMatrix) {
        if (LumenShaderManager.INSTANCE != null) LumenShaderManager.INSTANCE.prepareWorld(mainRenderTarget, projectionMatrix);
    }
    /** 26.3 clears hand depth in render3dHud, after the world and before the held item. */
    @Inject(method = "render3dHud", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;clearDepthTexture(Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V"))
    private void lumen$captureWorldBeforeHand(CallbackInfo ci) {
        if (LumenShaderManager.INSTANCE != null) LumenShaderManager.INSTANCE.captureWorld(mainRenderTarget);
    }
    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void lumen$restoreProjection(CallbackInfo ci) {
        if(org.enyo.lumen.client.dev.RenderPerformanceProbe.ENABLED)org.enyo.lumen.client.dev.TerrainDepthParity.frame(mainRenderTarget);
        if(org.enyo.lumen.client.render.TerrainOptions.OCCLUSION)org.enyo.lumen.client.render.TerrainOcclusion.endFrame();
        if (lumen$originalProjection != null) {
            ((GameRenderer)(Object)this).gameRenderState().levelRenderState.cameraRenderState.projectionMatrix.set(lumen$originalProjection);
            lumen$originalProjection = null;
        }
    }
    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void lumen$captureHandColor(CallbackInfo ci) {
        if (LumenShaderManager.INSTANCE != null) LumenShaderManager.INSTANCE.captureHand(mainRenderTarget);
    }
    // After world rendering and vanilla effects, before depth clear and HUD rendering.
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V"))
    private void lumen$renderNativePack(CallbackInfo ci) {
        if (((GameRenderer)(Object)this).gameRenderState().shouldRenderLevel && minecraft.level != null && minecraft.isGameLoadFinished() && LumenShaderManager.INSTANCE != null) {
            LumenShaderManager.INSTANCE.renderWorld(mainRenderTarget);
        }
    }
    /** Packs draw their own translucency; Minecraft 26.3's order-independent path would bypass it. */
    @Inject(method = "useImprovedTransparency", at = @At("HEAD"), cancellable = true)
    private void lumen$classicTransparency(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        var manager = LumenShaderManager.INSTANCE;
        if (manager != null && manager.activeRenderer() != null) cir.setReturnValue(false);
    }
    @Inject(method = "close", at = @At("HEAD"))
    private void lumen$closeNativePack(CallbackInfo ci) {
        if (LumenShaderManager.INSTANCE != null) LumenShaderManager.INSTANCE.close();
    }
}
