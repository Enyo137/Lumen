package org.enyo.lumen.mixin.client;

import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import org.enyo.lumen.client.render.TerrainUploadBudget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Retains Sodium's size budget, priority queues, estimator and unlimited loading-screen path. */
@Mixin(value=RenderSectionManager.class, remap=false)
public abstract class SodiumUploadBudgetMixin {
    @Shadow private long averageFrameDuration;
    @ModifyArg(method="updateChunks",at=@At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/estimation/LimitedResourceBudget;<init>(JJ)V"),index=0)
    private long lumen$uploadBudget(long original) {
        var manager=org.enyo.lumen.client.LumenShaderManager.INSTANCE;
        return org.enyo.lumen.client.render.TerrainOptions.UPLOAD_BUDGET&&(manager==null||manager.activeRenderer()==null)
                ? Math.min(original,TerrainUploadBudget.nanos(averageFrameDuration)) : original;
    }
}
