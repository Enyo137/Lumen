package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.enyo.lumen.client.render.*;
import org.spongepowered.asm.mixin.Mixin;

/** Held items report their item material ID to the hand stage. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class HandItemMaterialMixin {
    @WrapMethod(method="submitArmWithItem")
    private void lumen$handItem(PlayerRenderState player,FirstPersonHandsAndItemsRenderState state,float tick,float rotation,InteractionHand hand,float attack,ItemStack stack,float height,
            PoseStack pose,SubmitNodeCollector collector,int light,Operation<Void> original){
        if(!GeometryHooks.active(GeometryStage.HAND)){original.call(player,state,tick,rotation,hand,attack,stack,height,pose,collector,light);return;}
        var ids=GeometryHooks.materials();int id=ids==null||stack.isEmpty()?-1:ids.item(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        var previous=GeometryHooks.push(GeometryStage.HAND,id);
        try{original.call(player,state,tick,rotation,hand,attack,stack,height,pose,collector,light);}finally{GeometryHooks.restore(previous);}
    }
}
