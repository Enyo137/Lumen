package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import org.enyo.lumen.client.render.WorldRenderPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Minecraft's world passes become Lumen proxies that switch to each draw category's attachments. */
@Mixin(FrontendCommandEncoder.class)
public abstract class SpecialPassMixin {
    @Inject(method="createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;",at=@At("HEAD"),cancellable=true)
    private void lumen$world(RenderPassDescriptor descriptor,CallbackInfoReturnable<RenderPass> cir){
        var pass=WorldRenderPass.wrap((CommandEncoder)(Object)this,descriptor);
        if(pass!=null)cir.setReturnValue(pass);
    }
}
