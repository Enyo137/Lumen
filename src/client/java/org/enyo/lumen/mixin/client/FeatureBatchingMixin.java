package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.enyo.lumen.client.render.FeatureBatching;
import org.enyo.lumen.client.render.RenderTypeStageAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer$Group")
abstract class FeatureBatchingMixin {
    @Shadow @Final private List<StagedVertexBuffer.Draw> draws;
    @Shadow @Final private List<PreparedRenderType> drawRenderTypes;
    @Shadow private RenderType lastRenderType;
    @Shadow private StagedVertexBuffer.Draw lastDraw;

    @Inject(method = "getOrAddDraw", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/rendertype/RenderType;sortOnUpload()Z"), cancellable = true)
    private void lumen$consolidateAdjacent(RenderType type, CallbackInfoReturnable<StagedVertexBuffer.Draw> info,
                                           @Local PreparedRenderType prepared) {
        // Extending an earlier draw could move vertices before an intervening draw.
        if (!FeatureBatching.ENABLED || lastDraw == null || lastDraw != draws.getLast()
                || type.sortOnUpload() || lastRenderType.sortOnUpload() || !type.canConsolidateConsecutiveGeometry()) return;
        var previous = (RenderTypeStageAccess) lastRenderType;
        var next = (RenderTypeStageAccess) type;
        if (previous.lumen$stage() != next.lumen$stage() || previous.lumen$materialId() != next.lumen$materialId()
                || lastRenderType.primitiveTopology() != type.primitiveTopology()
                || lastRenderType.format() != type.format()) return;
        if (FeatureBatching.compatible(drawRenderTypes.getLast(), prepared)) info.setReturnValue(lastDraw);
    }
}
