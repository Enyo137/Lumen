package org.enyo.lumen.mixin.client;

import java.util.HashMap;
import java.util.Map;
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import org.enyo.lumen.client.render.ShadowRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Region-owned shadow batches never replace scene preparation. */
@Mixin(value=RenderRegion.class, remap=false)
public abstract class SodiumShadowBatchMixin {
    @Unique private final Map<TerrainRenderPass,MultiDrawBatch> lumen$shadowBatches=new HashMap<>();

    @Inject(method="getCachedBatch",at=@At("HEAD"),cancellable=true)
    private void lumen$shadowBatch(TerrainRenderPass pass,CallbackInfoReturnable<MultiDrawBatch> ci){
        if(ShadowRenderer.drawing!=null)ci.setReturnValue(lumen$shadowBatches.computeIfAbsent(pass,
                ignored->MultiDrawBatch.newBatch(ModelQuadFacing.COUNT*RenderRegion.REGION_SIZE+1)));
    }
    @Inject(method="clearAllCachedBatches",at=@At("HEAD"),cancellable=true)
    private void lumen$invalidate(CallbackInfo ci){
        org.enyo.lumen.client.render.ShadowBatchEpoch.invalidate();
        lumen$shadowBatches.values().forEach(MultiDrawBatch::clear);
        // prepareForRender() invalidates only the active visibility domain.
        if(ShadowRenderer.drawing!=null)ci.cancel();
    }
    @Inject(method="clearCachedBatchFor",at=@At("HEAD"),cancellable=true)
    private void lumen$invalidatePass(TerrainRenderPass pass,CallbackInfo ci){
        org.enyo.lumen.client.render.ShadowBatchEpoch.invalidate();
        var batch=lumen$shadowBatches.get(pass);if(batch!=null)batch.clear();
        if(ShadowRenderer.drawing!=null)ci.cancel();
    }
    @Inject(method="delete",at=@At("HEAD"))
    private void lumen$delete(CallbackInfo ci){
        org.enyo.lumen.client.render.ShadowBatchEpoch.invalidate();
        lumen$shadowBatches.values().forEach(MultiDrawBatch::delete);lumen$shadowBatches.clear();
    }
}
