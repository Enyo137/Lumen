package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import java.util.List;
import net.minecraft.client.renderer.feature.*;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.enyo.lumen.client.render.GeometryHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(RenderTypeFeatureRenderer.class)
public abstract class FeatureStageMixin {
    @WrapOperation(method = "prepareGroup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/RenderTypeFeatureRenderer;buildGroup(Lnet/minecraft/client/renderer/feature/FeatureFrameContext;Ljava/util/List;)V"))
    private void lumen$prepare(RenderTypeFeatureRenderer<?> renderer, FeatureFrameContext context,
            List<? extends SubmitNode> submits, Operation<Void> original) {
        if (!GeometryHooks.hasSubmissions()) {
            original.call(renderer, context, submits); return;
        }
        // Keep each stage's consecutive submits together, retaining native item/glint ordering.
        for (int start = 0; start < submits.size();) {
            var stage = GeometryHooks.scope(submits.get(start));
            int end = start + 1;
            while (end < submits.size() && java.util.Objects.equals(GeometryHooks.scope(submits.get(end)),stage)) end++;
            var previous = GeometryHooks.push(stage);
            try { original.call(renderer, context, submits.subList(start, end)); }
            finally { GeometryHooks.restore(previous); }
            start = end;
        }
    }
    @ModifyVariable(method = "getVertexBuilder", at = @At("HEAD"), argsOnly = true)
    private RenderType lumen$type(RenderType type) { return GeometryHooks.tagged(type); }
}
