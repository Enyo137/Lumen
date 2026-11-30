package org.enyo.lumen.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Transparency;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.LumenShaderManager;

public final class PlayerSkinRenderType {
    public enum Kind { SOLID, CUTOUT, TRANSLUCENT }

    private static final boolean VANILLA = Boolean.getBoolean("lumen.benchmark.vanillaSkins");
    private static final Map<AbstractTexture, Transparency> KNOWN = Collections.synchronizedMap(new WeakHashMap<>());

    private PlayerSkinRenderType() {}

    public static RenderType get(Identifier skin) {
        var manager = LumenShaderManager.INSTANCE;
        if (VANILLA || manager == null || manager.activeRenderer() == null) return RenderTypes.entityTranslucent(skin);
        return switch (classify(transparency(Minecraft.getInstance().getTextureManager().getTexture(skin)))) {
            case SOLID -> RenderTypes.entitySolid(skin);
            case CUTOUT -> RenderTypes.entityCutout(skin);
            case TRANSLUCENT -> RenderTypes.entityTranslucent(skin);
        };
    }

    public static Kind classify(Transparency transparency) {
        if (transparency == null || transparency.hasTranslucent()) return Kind.TRANSLUCENT;
        return transparency.hasTransparent() ? Kind.CUTOUT : Kind.SOLID;
    }

    private static Transparency transparency(AbstractTexture texture) {
        var known = KNOWN.get(texture);
        if (known == null && texture instanceof DynamicTexture dynamic && dynamic.getPixels() != null) {
            known = dynamic.getPixels().computeTransparency();
            KNOWN.put(texture, known);
        }
        return known;
    }

    public static boolean isSkin(Identifier location) {
        return location.getPath().startsWith("textures/entity/player/");
    }

    public static void loaded(AbstractTexture texture, NativeImage image) {
        KNOWN.put(texture, image.computeTransparency());
    }

    public static void invalidate(AbstractTexture texture) {
        KNOWN.remove(texture);
    }
}
