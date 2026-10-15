package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.BoatRenderer;
import net.minecraft.client.renderer.entity.state.BoatRenderState;
import org.enyo.lumen.client.render.BoatWaterMask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BoatRenderer.class)
public abstract class BoatWaterMaskMixin {
    @Inject(method="submitTypeAdditions",at=@At("HEAD"),cancellable=true)
    private void lumen$waterPatch(BoatRenderState state,PoseStack pose,SubmitNodeCollector collector,int light,CallbackInfo ci){
        if(!state.isUnderWater)BoatWaterMask.capture(pose.last().pose());
        if(net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment()&&BoatWaterMask.debugSkipNative)ci.cancel();
    }
}
