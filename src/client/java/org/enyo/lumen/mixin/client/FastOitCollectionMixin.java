package org.enyo.lumen.mixin.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import net.minecraft.client.renderer.feature.phase.TranslucentFeatureRenderPhase;
import org.enyo.lumen.client.render.FastTransparency;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Under OIT, shadows, name tags and text get their own phases, drawn once (see FastTransparency). */
@Mixin(SubmitNodeCollection.class)
public abstract class FastOitCollectionMixin implements FastTransparency.Phases {
    @Shadow @Final @Mutable public SimpleFeatureRenderPhase shadows;
    @Shadow @Final @Mutable public SimpleFeatureRenderPhase nameTags;
    @Shadow @Final @Mutable public SimpleFeatureRenderPhase texts;
    @Shadow @Final @Mutable private List<FeatureRenderPhase<?>> allPhases;
    @Unique private boolean lumen$classicOverlays;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void lumen$splitOverlays(boolean useImprovedTransparency, TranslucentFeatureRenderPhase seeThrough, CallbackInfo ci) {
        if (!useImprovedTransparency || !FastTransparency.classicOverlays) return;
        shadows = new SimpleFeatureRenderPhase();
        nameTags = new SimpleFeatureRenderPhase();
        texts = new SimpleFeatureRenderPhase();
        var phases = new ArrayList<FeatureRenderPhase<?>>(allPhases);
        phases.addAll(List.of(shadows, nameTags, texts));
        allPhases = List.copyOf(phases);
        lumen$classicOverlays = true;
    }

    @Override public boolean lumen$classicOverlays() { return lumen$classicOverlays; }
}
