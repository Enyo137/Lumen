package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.enyo.lumen.client.crowd.CrowdOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
public class CrowdVisibilityRendererMixin {
    @Unique private EntityRenderer<?, ?> lumenCrowd$avatar;

    @WrapOperation(method = "shouldRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;getRenderer(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/client/renderer/entity/EntityRenderer;"))
    private EntityRenderer<?, ?> lumenCrowd$visibilityRenderer(EntityRenderDispatcher self, Entity entity, Operation<EntityRenderer<?, ?>> original) {
        if (!(entity instanceof AbstractClientPlayer) || !CrowdOptions.TICK_SHORTCUTS) return original.call(self, entity);
        EntityRenderer<?, ?> avatar = lumenCrowd$avatar;
        if (avatar == null) lumenCrowd$avatar = avatar = original.call(self, entity);
        return avatar;
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void lumenCrowd$reload(CallbackInfo ci) { lumenCrowd$avatar = null; }
}
