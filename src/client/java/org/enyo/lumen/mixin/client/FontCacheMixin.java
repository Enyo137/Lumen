package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.enyo.lumen.client.render.PreparedTextCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Font.class)
public abstract class FontCacheMixin {
    @Shadow
    public abstract boolean isBidirectional();

    @Unique
    private final PreparedTextCache lumen$cache = new PreparedTextCache();
    @Unique
    private int lumen$prepareDepth;
    @Unique
    private boolean lumen$uncacheable;

    @Inject(method = "getGlyph", at = @At("HEAD"))
    private void lumen$trackUncacheable(int codePoint, Style style, CallbackInfoReturnable<?> cir) {
        if (lumen$prepareDepth > 0 && !lumen$uncacheable) {
            if ((style.isObfuscated() && codePoint != ' ') || !(style.getFont() instanceof FontDescription.Resource)) {
                lumen$uncacheable = true;
            }
        }
    }

    @WrapMethod(method = "prepareText(Ljava/lang/String;FFIZI)Lnet/minecraft/client/gui/Font$PreparedText;")
    private Font.PreparedText lumen$cacheString(String text, float x, float y, int color, boolean dropShadow, int backgroundColor,
                                                Operation<Font.PreparedText> original) {
        if (!PreparedTextCache.ENABLED || text == null || !RenderSystem.isOnRenderThread()) {
            return original.call(text, x, y, color, dropShadow, backgroundColor);
        }
        boolean rtl = isBidirectional();
        Font.PreparedText cached = lumen$cache.getString(text, x, y, color, dropShadow, backgroundColor, rtl);
        if (cached != null) return cached;

        boolean prevUncacheable = lumen$uncacheable;
        lumen$uncacheable = false;
        lumen$prepareDepth++;
        try {
            Font.PreparedText result = original.call(text, x, y, color, dropShadow, backgroundColor);
            if (!lumen$uncacheable && result != null) {
                lumen$cache.putString(text, x, y, color, dropShadow, backgroundColor, rtl, result);
            }
            return result;
        } finally {
            lumen$prepareDepth--;
            lumen$uncacheable = prevUncacheable || lumen$uncacheable;
        }
    }

    @WrapMethod(method = "prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;")
    private Font.PreparedText lumen$cacheSequence(FormattedCharSequence text, float x, float y, int color, boolean dropShadow,
                                                  boolean includeEmpty, int backgroundColor, Operation<Font.PreparedText> original) {
        if (!PreparedTextCache.ENABLED || text == null || !RenderSystem.isOnRenderThread()) {
            return original.call(text, x, y, color, dropShadow, includeEmpty, backgroundColor);
        }
        Font.PreparedText cached = lumen$cache.getSequence(text, x, y, color, dropShadow, includeEmpty, backgroundColor, false);
        if (cached != null) return cached;
        Object key = lumen$cache.takeSequenceMissKey();

        boolean prevUncacheable = lumen$uncacheable;
        lumen$uncacheable = false;
        lumen$prepareDepth++;
        try {
            Font.PreparedText result = original.call(text, x, y, color, dropShadow, includeEmpty, backgroundColor);
            if (!lumen$uncacheable && result != null) {
                lumen$cache.putSequence(key, result);
            }
            return result;
        } finally {
            lumen$prepareDepth--;
            lumen$uncacheable = prevUncacheable || lumen$uncacheable;
        }
    }

    @WrapMethod(method = "prepare8xTextOutline")
    private Font.PreparedText lumen$cacheOutline(FormattedCharSequence text, float x, float y, int color,
                                                 Operation<Font.PreparedText> original) {
        if (!PreparedTextCache.ENABLED || text == null || !RenderSystem.isOnRenderThread()) {
            return original.call(text, x, y, color);
        }
        Font.PreparedText cached = lumen$cache.getSequence(text, x, y, color, false, false, 0, true);
        if (cached != null) return cached;
        Object key = lumen$cache.takeSequenceMissKey();

        boolean prevUncacheable = lumen$uncacheable;
        lumen$uncacheable = false;
        lumen$prepareDepth++;
        try {
            Font.PreparedText result = original.call(text, x, y, color);
            if (!lumen$uncacheable && result != null) {
                lumen$cache.putSequence(key, result);
            }
            return result;
        } finally {
            lumen$prepareDepth--;
            lumen$uncacheable = prevUncacheable || lumen$uncacheable;
        }
    }
}
