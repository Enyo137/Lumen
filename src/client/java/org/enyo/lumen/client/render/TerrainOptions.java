package org.enyo.lumen.client.render;

public final class TerrainOptions {
    private TerrainOptions() {}
    public static final boolean UPLOAD_BUDGET_FORCED_OFF=Boolean.getBoolean("lumen.terrain.disableUploadBudget");
    public static final boolean DRAW_LISTS_FORCED_OFF=Boolean.getBoolean("lumen.terrain.disableDrawLists");
    public static final boolean CACHE_LOCALITY=Boolean.getBoolean("lumen.terrain.cacheLocality");
    public static boolean UPLOAD_BUDGET=!UPLOAD_BUDGET_FORCED_OFF;
    public static boolean DRAW_LISTS=!DRAW_LISTS_FORCED_OFF;

    public static boolean OCCLUSION=Boolean.parseBoolean(System.getProperty("lumen.terrain.occlusion","false"));
}
