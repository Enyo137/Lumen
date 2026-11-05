package org.enyo.lumen.client.crowd;

/**
 * Switches for the large-crowd player optimisations (ported from ActorBot Optimiser). Read on the
 * render thread; each is checked per frame, so changing one takes effect on the next frame.
 * The saved values come from lumen.properties (Lumen settings, "Player Rendering"). The system
 * properties -Dlumen.crowd.disable=true (all) or -Dlumen.crowd.disable{Instancing,GlDedup,
 * AttributeCache}=true force a feature off regardless of the saved setting.
 * Mutable so the crowd smoke test can A/B against vanilla in one session.
 */
public final class CrowdOptions {
    private static final boolean ALL_OFF = Boolean.getBoolean("lumen.crowd.disable");
    public static final boolean INSTANCING_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableInstancing");
    public static final boolean GL_DEDUP_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableGlDedup");
    public static final boolean ATTRIBUTE_CACHE_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableAttributeCache");

    /** GPU-instanced vanilla player bodies, armour and held items (one draw per pipeline instead of one per skin). */
    public static boolean INSTANCING = !INSTANCING_FORCED_OFF;
    /** Drop GL re-binds of state already bound in the current render pass (GL backend only). */
    public static boolean GL_DEDUP = !GL_DEDUP_FORCED_OFF;
    /** Cache name-tag attribute instances per entity instead of a hash lookup per frame. */
    public static boolean ATTRIBUTE_CACHE = !ATTRIBUTE_CACHE_FORCED_OFF;
    /**
     * Pose instanced players (setupAnim + part matrices) on worker threads, each with its own model
     * copy. -Dlumen.crowd.disableParallelPoses=true keeps it on the render thread (e.g. if another
     * mod's setupAnim hook isn't thread-safe). Part of instancing; not a separate saved setting.
     */
    /**
     * Instanced player bodies hide the see-through copy of name tags behind them (a visual change
     * from vanilla, which shows tags through players). Saved as playerNameTagOcclusion.
     */
    public static final boolean NAME_TAG_OCCLUSION_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableNameTagOcclusion");
    public static boolean NAME_TAG_OCCLUSION = !NAME_TAG_OCCLUSION_FORCED_OFF;
    public static boolean PARALLEL_POSES = !ALL_OFF && !Boolean.getBoolean("lumen.crowd.disableParallelPoses");

    /** Applies the saved settings; a feature forced off by a system property stays off. */
    public static void configure(boolean instancing, boolean glDedup, boolean attributeCache) {
        INSTANCING = instancing && !INSTANCING_FORCED_OFF;
        GL_DEDUP = glDedup && !GL_DEDUP_FORCED_OFF;
        ATTRIBUTE_CACHE = attributeCache && !ATTRIBUTE_CACHE_FORCED_OFF;
    }

    public static void configureNameTags(boolean occlusion) {
        NAME_TAG_OCCLUSION = occlusion && !NAME_TAG_OCCLUSION_FORCED_OFF;
    }

    /** The no-visual-change switches only; name-tag occlusion is a deliberate visual change and stays as it is. */
    public static void setAll(boolean enabled) {
        INSTANCING = enabled;
        GL_DEDUP = enabled;
        ATTRIBUTE_CACHE = enabled;
    }

    private CrowdOptions() {}
}
