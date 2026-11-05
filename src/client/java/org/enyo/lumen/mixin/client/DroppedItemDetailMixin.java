package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.enyo.lumen.client.render.DroppedItemDetail;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ItemEntityRenderer.class)
public abstract class DroppedItemDetailMixin {
    @WrapMethod(method = "submit(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V")
    private void lumen$detail(ItemEntityRenderState state, PoseStack pose, SubmitNodeCollector collector,
                              CameraRenderState camera, Operation<Void> original) {
        int count = state.count;
        int copies = DroppedItemDetail.copies(count, state.distanceToCameraSq, state.appearsGlowing());
        long start = DroppedItemDetail.MEASURE ? System.nanoTime() : 0;
        state.count = copies;
        try {
            original.call(state, pose, collector, camera);
        } finally {
            // Render state can be reused by another pass; never leave the reduced count behind.
            state.count = count;
            if (DroppedItemDetail.MEASURE) {
                DroppedItemDetail.submissions++;
                DroppedItemDetail.originalCopies += count;
                DroppedItemDetail.renderedCopies += copies;
                DroppedItemDetail.submitNanos += System.nanoTime() - start;
            }
        }
    }
}
