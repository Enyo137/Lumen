package org.enyo.lumen.client.crowd;

public final class CrowdOptions {
    private static final boolean ALL_OFF = Boolean.getBoolean("lumen.crowd.disable");
    public static final boolean INSTANCING_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableInstancing");
    public static final boolean GL_DEDUP_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableGlDedup");
    public static final boolean ATTRIBUTE_CACHE_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableAttributeCache");

    public static boolean INSTANCING = !INSTANCING_FORCED_OFF;

    public static boolean GL_DEDUP = !GL_DEDUP_FORCED_OFF;

    public static boolean ATTRIBUTE_CACHE = !ATTRIBUTE_CACHE_FORCED_OFF;

    public static final boolean NAME_TAG_OCCLUSION_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableNameTagOcclusion");
    public static boolean NAME_TAG_OCCLUSION = !NAME_TAG_OCCLUSION_FORCED_OFF;
    public static final boolean PARALLEL_POSES_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableParallelPoses");
    public static boolean PARALLEL_POSES = !PARALLEL_POSES_FORCED_OFF;

    public static final boolean TRIMS_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableTrims");
    public static boolean TRIMS = !TRIMS_FORCED_OFF;

    public static final boolean CAPES_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableCapes");
    public static boolean CAPES = !CAPES_FORCED_OFF;

    public static final boolean SHIELDS_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableShields");
    public static boolean SHIELDS = !SHIELDS_FORCED_OFF;

    public static final boolean TICK_SHORTCUTS_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableTickShortcuts");
    public static boolean TICK_SHORTCUTS = !TICK_SHORTCUTS_FORCED_OFF;

    public static final boolean LOD_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableLod");
    public static boolean LOD = !LOD_FORCED_OFF;
    public static int LOD_THRESHOLD = Integer.getInteger("lumen.crowd.lodThreshold", 100);

    public static int INSTANCING_THRESHOLD = Integer.getInteger("lumen.crowd.instancingThreshold", 32);

    public static int CROWD_TAG_DISTANCE = Integer.getInteger("lumen.crowd.tagDistance", 0);

    public static void configureLod(boolean lod) {
        LOD = lod && !LOD_FORCED_OFF;
    }

    public static final boolean OCCLUSION_FORCED_OFF = ALL_OFF || Boolean.getBoolean("lumen.crowd.disableOcclusion");
    public static boolean OCCLUSION = !OCCLUSION_FORCED_OFF;

    public static void configureOcclusion(boolean occlusion) {
        OCCLUSION = occlusion && !OCCLUSION_FORCED_OFF;
    }

    public static void configure(boolean instancing, boolean glDedup, boolean attributeCache) {
        INSTANCING = instancing && !INSTANCING_FORCED_OFF;
        GL_DEDUP = glDedup && !GL_DEDUP_FORCED_OFF;
        ATTRIBUTE_CACHE = attributeCache && !ATTRIBUTE_CACHE_FORCED_OFF;
    }

    public static void configureNameTags(boolean occlusion) {
        NAME_TAG_OCCLUSION = occlusion && !NAME_TAG_OCCLUSION_FORCED_OFF;
    }

    private CrowdOptions() {}
}
