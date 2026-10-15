package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import org.enyo.lumen.client.render.TerrainPassHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FrontendRenderPass.class)
public abstract class PbrRenderPassMixin {
    @Inject(method="setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)V",at=@At("RETURN"))
    private void lumen$maps(String name,GpuTextureView view,GpuSampler sampler,CallbackInfo ci){
        if(view!=null&&(name.equals("Sampler0")||name.equals("u_BlockTex")))TerrainPassHooks.bindMaterials((RenderPass)(Object)this,view);
    }
}
