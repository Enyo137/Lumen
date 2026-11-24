package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.enyo.lumen.client.render.AnimatedItemAtlasAccess;
import org.enyo.lumen.client.render.FeatureBatching;
import org.enyo.lumen.client.render.VulkanPackRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Uses a full clear for several animated icons while vanilla keeps drawing each icon. */
@Mixin(GuiRenderer.class)
abstract class GuiAnimatedItemsMixin {
    @Unique private static final int MIN_ANIMATED_ITEMS = 8;
    @Unique private static final int MAX_ATLAS_SIZE = 512;
    @Shadow @Final private GuiRenderState renderState;
    @Shadow @Final private FeatureRenderDispatcher featureRenderDispatcher;
    @Unique private final Set<Object> lumen$animatedModels = new HashSet<>();
    @Unique private GuiItemAtlas lumen$animatedAtlas;
    @Unique private boolean lumen$useAnimatedAtlas;
    @Unique private boolean lumen$animatedAtlasUsedThisFrame;

    @WrapMethod(method = "prepareItemElements")
    private void lumen$resetPreparation(Operation<Void> original) {
        try {
            original.call();
        } finally {
            lumen$useAnimatedAtlas = false;
            lumen$animatedModels.clear();
        }
    }

    @WrapOperation(method = "prepareItemElements", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/render/GuiRenderer;prepareItemAtlas(Ljava/util/Set;I)Lnet/minecraft/client/gui/render/GuiItemAtlas;"))
    private GuiItemAtlas lumen$prepareAnimatedItems(GuiRenderer renderer, Set<Object> models, int slotSize,
                                                   Operation<GuiItemAtlas> original) {
        if (FeatureBatching.ENABLED && !lumen$animatedAtlasUsedThisFrame && models.size() >= MIN_ANIMATED_ITEMS
                && VulkanPackRenderer.isVulkan()) {
            renderState.forEachItem(item -> {
                var state = item.itemStackRenderState();
                if (item.oversizedItemBounds() == null && state.isAnimated()) lumen$animatedModels.add(state.getModelIdentity());
            });
            if (lumen$animatedModels.size() >= MIN_ANIMATED_ITEMS) lumen$prepareAnimatedAtlas(slotSize);
        }
        return original.call(renderer, models, slotSize);
    }

    @Unique private void lumen$prepareAnimatedAtlas(int slotSize) {
        int size = GuiItemAtlas.computeTextureSizeFor(slotSize, lumen$animatedModels.size());
        if (size > MAX_ATLAS_SIZE || (size / slotSize) * (size / slotSize) < lumen$animatedModels.size()) return;
        if (lumen$animatedAtlas == null || lumen$animatedAtlas.textureSize() < size) {
            lumen$closeAnimatedAtlas();
            lumen$animatedAtlas = new GuiItemAtlas(featureRenderDispatcher, size, slotSize);
        }
        if (!lumen$animatedAtlas.tryPrepareFor(lumen$animatedModels)) return;
        ((AnimatedItemAtlasAccess) (Object) lumen$animatedAtlas).lumen$clearAnimatedBatch();
        lumen$useAnimatedAtlas = true;
        lumen$animatedAtlasUsedThisFrame = true;
    }

    @WrapOperation(method = "lambda$prepareItemElements$0", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/render/GuiItemAtlas;getOrUpdate(Lnet/minecraft/client/renderer/item/TrackingItemStackRenderState;)Lnet/minecraft/client/gui/render/GuiItemAtlas$SlotView;"))
    private GuiItemAtlas.SlotView lumen$animatedSlot(GuiItemAtlas atlas, TrackingItemStackRenderState state,
                                                    Operation<GuiItemAtlas.SlotView> original) {
        if (lumen$useAnimatedAtlas && state.isAnimated() && lumen$animatedModels.contains(state.getModelIdentity())) {
            var slot = original.call(lumen$animatedAtlas, state);
            if (slot != null) return slot;
        }
        return original.call(atlas, state);
    }

    @Inject(method = "endFrame", at = @At("RETURN"))
    private void lumen$endAtlasFrame(CallbackInfo info) {
        if (lumen$animatedAtlas != null && lumen$animatedAtlasUsedThisFrame) lumen$animatedAtlas.endFrame();
        lumen$animatedAtlasUsedThisFrame = false;
    }

    @Inject(method = {"invalidateItemAtlas", "close"}, at = @At("HEAD"))
    private void lumen$releaseAnimatedAtlas(CallbackInfo info) { lumen$closeAnimatedAtlas(); }

    @Unique private void lumen$closeAnimatedAtlas() {
        if (lumen$animatedAtlas != null) lumen$animatedAtlas.close();
        lumen$animatedAtlas = null;
    }
}
