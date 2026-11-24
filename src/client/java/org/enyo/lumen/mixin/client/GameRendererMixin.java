package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.DeltaTracker;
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
    private void lumen$measureFrame(DeltaTracker tracker,boolean advance,CallbackInfo ci){org.enyo.lumen.client.dev.ContainerFrameTimings.begin();}
    @Inject(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/gui/render/GuiRenderer;render()V"))
    private void lumen$measureGui(DeltaTracker tracker,boolean advance,CallbackInfo ci){org.enyo.lumen.client.dev.ContainerFrameTimings.gui();}
    @Inject(method="render",at=@At("RETURN"))
    private void lumen$measureFinish(DeltaTracker tracker,boolean advance,CallbackInfo ci){
        org.enyo.lumen.client.dev.ContainerFrameTimings.end();
        if(minecraft.gui.screen() instanceof org.enyo.lumen.client.gui.ShaderLoadingScreen screen)screen.frameRendered();
    }
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
    private void lumen$loadingBackground(GameRenderer renderer, DeltaTracker tracker,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        if(!(minecraft.gui.screen() instanceof org.enyo.lumen.client.gui.ShaderLoadingScreen))original.call(renderer,tracker);
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void lumen$beginWorld(DeltaTracker deltaTracker, CallbackInfo ci) {
        org.enyo.lumen.client.render.TerrainOcclusion.beginFrame();
        if (LumenShaderManager.INSTANCE != null) lumen$originalProjection = LumenShaderManager.INSTANCE.beginWorld(
                mainRenderTarget, minecraft, ((GameRenderer)(Object)this).gameRenderState(), deltaTracker.getGameTimeDeltaPartialTick(false));
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setProjectionMatrix(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lcom/mojang/blaze3d/ProjectionType;)V", ordinal = 0, shift = At.Shift.AFTER))
    private void lumen$prepareWorld(DeltaTracker deltaTracker, CallbackInfo ci,
            @com.llamalad7.mixinextras.sugar.Local Matrix4f projectionMatrix) {
        if (LumenShaderManager.INSTANCE != null) LumenShaderManager.INSTANCE.prepareWorld(mainRenderTarget, projectionMatrix);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V"))
    private void lumen$captureWorldBeforeHand(DeltaTracker deltaTracker, CallbackInfo ci) {
        if (org.enyo.lumen.client.dev.RenderPerformanceProbe.ENABLED) org.enyo.lumen.client.dev.TerrainDepthParity.frame(mainRenderTarget);
        if (LumenShaderManager.INSTANCE != null) LumenShaderManager.INSTANCE.captureWorld(mainRenderTarget);
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void lumen$restoreProjection(DeltaTracker deltaTracker, CallbackInfo ci) {
        org.enyo.lumen.client.render.TerrainOcclusion.endFrame();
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
    private void lumen$renderNativePack(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
        if (advanceGameTime && minecraft.level != null && minecraft.isGameLoadFinished() && LumenShaderManager.INSTANCE != null) {
            LumenShaderManager.INSTANCE.renderWorld(mainRenderTarget);
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void lumen$closeNativePack(CallbackInfo ci) {
        if (LumenShaderManager.INSTANCE != null) LumenShaderManager.INSTANCE.close();
    }
}
