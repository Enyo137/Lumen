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
    public static final boolean PARALLEL_POSES_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableParallelPoses");
    public static boolean PARALLEL_POSES = !PARALLEL_POSES_FORCED_OFF;
    /**
     * Instanced armour trims and the glint over trimmed armour (part of instancing). Off: a bot with
     * any trimmed piece keeps all its armour vanilla, as before. -Dlumen.crowd.disableTrims=true.
     */
    public static final boolean TRIMS_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableTrims");
    public static boolean TRIMS = !TRIMS_FORCED_OFF;
    /** Instanced capes (part of instancing). Off: a caped bot draws its cape the vanilla way and can't use crowd LOD replay. */
    public static final boolean CAPES_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableCapes");
    public static boolean CAPES = !CAPES_FORCED_OFF;
    /** Instanced held shields with their banner patterns and glint (part of instancing). -Dlumen.crowd.disableShields=true. */
    public static final boolean SHIELDS_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableShields");
    public static boolean SHIELDS = !SHIELDS_FORCED_OFF;
    /**
     * Exact shortcuts in per-player client ticks (same results, cheaper checks; see CrowdPlayerTickMixin).
     * Part of the no-visual-change set; -Dlumen.crowd.disableTickShortcuts=true forces it off.
     */
    public static final boolean TICK_SHORTCUTS_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableTickShortcuts");
    public static boolean TICK_SHORTCUTS = !TICK_SHORTCUTS_FORCED_OFF;

    /**
     * Crowd level of detail (a deliberate visual trade-off, see {@link CrowdLod}): with more than
     * {@link #LOD_THRESHOLD} other players in view, players away from the camera and the crosshair
     * animate at a lower rate and draw no name tag or blob shadow. Saved as playerCrowdLod.
     */
    public static final boolean LOD_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableLod");
    public static boolean LOD = !LOD_FORCED_OFF;
    public static int LOD_THRESHOLD = Integer.getInteger("lumen.crowd.lodThreshold", 100);
    /**
     * Instancing (and with it parallel posing and name-tag occlusion) only runs with at least this
     * many other players in view: a handful of players draws the plain vanilla way, where instancing
     * saves nothing worth having. Held for a few seconds after the crowd leaves view, like crowd LOD.
     * -Dlumen.crowd.instancingThreshold=N (0: always instance).
     */
    public static int INSTANCING_THRESHOLD = Integer.getInteger("lumen.crowd.instancingThreshold", 32);
    /** Name tags of crowd-LOD players show within this many blocks (0: none). Players drawn in full keep vanilla's tags. */
    public static int CROWD_TAG_DISTANCE = Integer.getInteger("lumen.crowd.tagDistance", 0);

    public static void configureLod(boolean lod) {
        LOD = lod && !LOD_FORCED_OFF;
    }

    /**
     * Crowd occlusion (see {@link CrowdOcclusion}), under the same crowd gate as LOD: players
     * completely hidden behind other players are frozen (drawn from their last update, re-posed
     * every few frames) or, when far and deep in the crowd, not drawn at all. Hidden players draw no
     * name tag. Saved as playerCrowdOcclusion; -Dlumen.crowd.disableOcclusion=true forces it off.
     */
    public static final boolean OCCLUSION_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableOcclusion");
    public static boolean OCCLUSION = !OCCLUSION_FORCED_OFF;

    public static void configureOcclusion(boolean occlusion) {
        OCCLUSION = occlusion && !OCCLUSION_FORCED_OFF;
    }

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
        TICK_SHORTCUTS = enabled && !TICK_SHORTCUTS_FORCED_OFF;
        GL_DEDUP = enabled;
        ATTRIBUTE_CACHE = enabled;
    }

    private CrowdOptions() {}
}
