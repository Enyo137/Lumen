package org.enyo.lumen.mixin.client;

import com.seibel.distanthorizons.core.render.RenderParams;
import com.seibel.distanthorizons.core.wrapperInterfaces.minecraft.IProfilerWrapper;
import org.enyo.lumen.client.compat.DistantHorizonsBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional Distant Horizons 3.3 adapter: the active pack's dh_* programs draw DH's Vulkan LOD buffers. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.renderer.LodRenderer", remap = false)
public abstract class DistantHorizonsRendererMixin {
    @Inject(method = "renderTerrain(Lcom/seibel/distanthorizons/core/render/RenderParams;Lcom/seibel/distanthorizons/core/wrapperInterfaces/minecraft/IProfilerWrapper;Z)V", at = @At("HEAD"), cancellable = true)
    private void lumen$drawLods(RenderParams params, IProfilerWrapper profiler, boolean deferred, CallbackInfo ci) {
        if (DistantHorizonsBridge.draw(params, deferred)) ci.cancel();
    }
}
