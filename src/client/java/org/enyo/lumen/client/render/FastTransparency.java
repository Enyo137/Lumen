package org.enyo.lumen.client.render;

import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.LumenShaderManager;

/**
 * Makes Minecraft 26.3's "Improved Transparency" (order-independent transparency, OIT) cheaper.
 *
 * <p>OIT draws everything in its translucent phase three times (depth bounds, transmittance,
 * accumulate). Vanilla puts entity shadows, name tags and world text in that phase, so a crowd
 * pays for every shadow and tag three times. Those are drawn once instead, at the point where
 * classic transparency draws them: after the solid world, before translucent terrain, which OIT
 * then composites over them. They look as they do with the setting off.
 *
 * <p>OIT does not depend on draw order, so translucent terrain needs no sorting. Vanilla stops
 * re-sorting while OIT is on (LevelRenderer); Sodium does not, and keeps re-sorting translucent
 * sections as the camera moves, sometimes blocking a frame on a nearby section's sort. Lumen
 * turns Sodium's sorting off while OIT is on.
 */
public final class FastTransparency {
    private FastTransparency() {}

    /** {@code -Dlumen.oit.classicOverlays=false} puts shadows, name tags and text back into OIT. */
    public static boolean classicOverlays = !"false".equals(System.getProperty("lumen.oit.classicOverlays"));
    /** {@code -Dlumen.oit.skipSorting=false} keeps Sodium's translucent sorting while OIT is on. */
    public static boolean skipSodiumSorting = !"false".equals(System.getProperty("lumen.oit.skipSorting"));

    /** Whether Minecraft will use OIT: the option is on and no Lumen shaderpack forces classic transparency. */
    public static boolean oitWanted() {
        var client = Minecraft.getInstance();
        if (client == null || client.options == null || !client.options.improvedTransparency().get()) return false;
        var manager = LumenShaderManager.INSTANCE;
        return manager == null || manager.activeRenderer() == null;
    }

    /** Implemented by SubmitNodeCollection: true when its shadows, name tags and text were taken out of OIT. */
    public interface Phases {
        boolean lumen$classicOverlays();
    }
}
