package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.*;
import org.enyo.lumen.client.render.TerrainPassHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderPass.class)
public abstract class PbrRenderPassMixin {
    @Inject(method="bindTexture",at=@At("RETURN"))
    private void lumen$maps(String name, GpuTextureView view, GpuSampler sampler, CallbackInfo ci) {
        if (name.equals("Sampler0") || name.equals("u_BlockTex")) TerrainPassHooks.bindMaterials((RenderPass)(Object)this,view);
    }
}
