package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import org.enyo.lumen.client.crowd.FrameHolder;
import org.enyo.lumen.client.crowd.InstancedPlayers;
import org.enyo.lumen.client.render.FastTransparency;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the shadows, name tags and text that FastOitCollectionMixin took out of OIT, once, right
 * after the solid features. Under OIT the solid pass is the last pass on the main target before
 * OIT, so OIT's translucent terrain and entities composite over them, as classic transparency
 * draws translucent terrain over them.
 */
@Mixin(FeatureRenderDispatcher.PreparedFrame.class)
public abstract class FastOitFrameMixin {
    @Shadow private @Nullable FeatureFrameContext context;
    @Shadow private @Nullable SubmitNodeStorage submitNodeStorage;
    @Shadow protected abstract void executePhase(FeatureRenderPhase<?> phase, FeatureFrameContext context, RenderPass renderPass);

    @Inject(method = "executeSolid", at = @At("TAIL"))
    private void lumen$classicOverlays(RenderPass renderPass, CallbackInfo ci) {
        if (context == null || submitNodeStorage == null) return;
        // The same order as classic transparency's executeTranslucent, including the instanced
        // crowd's translucent pieces after the first shadows (drawTranslucent draws once per frame).
        for (SubmitNodeCollection collection : submitNodeStorage.getSubmitsPerOrder().values()) {
            if (!((FastTransparency.Phases) collection).lumen$classicOverlays()) continue;
            executePhase(collection.shadows, context, renderPass);
            InstancedPlayers.drawTranslucent(((FrameHolder) (Object) this).lumenCrowd$instances(), renderPass);
            executePhase(collection.nameTags, context, renderPass);
            executePhase(collection.texts, context, renderPass);
        }
    }
}
