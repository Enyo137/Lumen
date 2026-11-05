package org.enyo.lumen.client.crowd;

/**
 * Switches for the large-crowd player optimisations (ported from ActorBot Optimiser). Read on the
 * render thread. Disable everything with -Dlumen.crowd.disable=true, or one feature at a time.
 * Mutable so the crowd smoke test can A/B against vanilla in one session.
 */
public final class CrowdOptions {
    private static final boolean ALL_OFF = Boolean.getBoolean("lumen.crowd.disable");
    /** GPU-instanced vanilla player bodies (one draw per pipeline instead of one per skin). */
    public static boolean INSTANCING = !ALL_OFF && !Boolean.getBoolean("lumen.crowd.disableInstancing");
    /** Drop GL re-binds of state already bound in the current render pass (GL backend only). */
    public static boolean GL_DEDUP = !ALL_OFF && !Boolean.getBoolean("lumen.crowd.disableGlDedup");
    /** Cache name-tag attribute instances per entity instead of a hash lookup per frame. */
    public static boolean ATTRIBUTE_CACHE = !ALL_OFF && !Boolean.getBoolean("lumen.crowd.disableAttributeCache");

    public static void setAll(boolean enabled) {
        INSTANCING = enabled;
        GL_DEDUP = enabled;
        ATTRIBUTE_CACHE = enabled;
    }

    private CrowdOptions() {}
}
