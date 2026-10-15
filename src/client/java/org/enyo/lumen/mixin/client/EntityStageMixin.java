package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.enyo.lumen.client.render.*;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityStageMixin {
    @WrapMethod(method = "submit")
    private void lumen$scope(EntityRenderState state, CameraRenderState camera, double x, double y, double z,
            PoseStack pose, SubmitNodeCollector collector, Operation<Void> original) {
        if (!GeometryHooks.active(GeometryStage.ENTITY)) { original.call(state,camera,x,y,z,pose,collector); return; }
        var ids=GeometryHooks.materials();
        int id=ids==null||state.entityType==null?-1:ids.entity(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(state.entityType));
        var previous = GeometryHooks.push(GeometryStage.ENTITY,id);
        try { original.call(state, camera, x, y, z, pose, collector); }
        finally { GeometryHooks.restore(previous); }
    }
}
