package org.enyo.lumen.client.render;

/** Independent switches allow same-session measurements without changing terrain detail. Saved on the Terrain settings page. */
public final class TerrainOptions {
    private TerrainOptions() {}
    public static final boolean UPLOAD_BUDGET_FORCED_OFF=Boolean.getBoolean("lumen.terrain.disableUploadBudget");
    public static final boolean DRAW_LISTS_FORCED_OFF=Boolean.getBoolean("lumen.terrain.disableDrawLists");
    public static final boolean CACHE_LOCALITY=Boolean.getBoolean("lumen.terrain.cacheLocality");
    public static boolean UPLOAD_BUDGET=!UPLOAD_BUDGET_FORCED_OFF;
    public static boolean DRAW_LISTS=!DRAW_LISTS_FORCED_OFF;
    // Experimental terrain queries are independent of player occlusion. Keep native terrain
    // visibility by default until moving-world coverage establishes conservative rejection.
    public static boolean OCCLUSION=Boolean.parseBoolean(System.getProperty("lumen.terrain.occlusion","false"));
}
