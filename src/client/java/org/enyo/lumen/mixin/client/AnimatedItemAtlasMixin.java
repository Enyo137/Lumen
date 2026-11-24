package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.gui.render.GuiRenderer;
import org.enyo.lumen.client.render.AnimatedItemAtlasAccess;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GuiItemAtlas.class)
abstract class AnimatedItemAtlasMixin implements AnimatedItemAtlasAccess {
    @Shadow @Final private GpuTexture texture;
    @Shadow @Final private GpuTexture depthTexture;
    @Unique private boolean lumen$clearedAsBatch;

    @Override public void lumen$clearAnimatedBatch() {
        RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(texture, GuiRenderer.CLEAR_COLOR, depthTexture, 0.0);
        lumen$clearedAsBatch = true;
    }

    @WrapWithCondition(method = "drawToSlot", at = @At(value = "INVOKE", target =
            "Lcom/mojang/blaze3d/systems/CommandEncoder;clearColorAndDepthTextures(Lcom/mojang/blaze3d/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/blaze3d/textures/GpuTexture;DIIII)V"))
    private boolean lumen$clearOnlyUnbatchedSlots(CommandEncoder encoder, GpuTexture color, Vector4fc clearColor,
                                                   GpuTexture depth, double clearDepth, int x, int y, int width, int height) {
        return !lumen$clearedAsBatch;
    }
}
