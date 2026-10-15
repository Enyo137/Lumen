package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.enyo.lumen.client.render.*;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityStageMixin {
    @WrapMethod(method = "submit")
    private void lumen$scope(BlockEntityRenderState state, PoseStack pose, SubmitNodeCollector collector,
            CameraRenderState camera, Operation<Void> original) {
        if (!GeometryHooks.active(GeometryStage.BLOCK_ENTITY)) { original.call(state,pose,collector,camera); return; }
        var ids=GeometryHooks.materials();int id=ids==null?-1:ids.block(((BlockEntityStateMaterialAccessor)state).lumen$blockState());
        var previous = GeometryHooks.push(GeometryStage.BLOCK_ENTITY,id);
        try { original.call(state, pose, collector, camera); }
        finally { GeometryHooks.restore(previous); }
    }
}
