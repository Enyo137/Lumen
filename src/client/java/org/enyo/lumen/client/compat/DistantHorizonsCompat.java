package org.enyo.lumen.client.compat;

import net.fabricmc.loader.api.FabricLoader;

/** Optional Distant Horizons integration. DH types stay in {@link DistantHorizonsBridge}, loaded only when DH is installed. */
public final class DistantHorizonsCompat {
    private static final boolean LOADED=FabricLoader.getInstance().isModLoaded("distanthorizons");
    /** EDhApiBlockMaterial order; Iris exposes these to dhMaterialId comparisons. */
    private static final String[] MATERIALS={"UNKNOWN","LEAVES","STONE","WOOD","METAL","DIRT","LAVA","DEEPSLATE","SNOW","SAND","TERRACOTTA","NETHER_STONE","WATER","GRASS","AIR","ILLUMINATED"};
    private DistantHorizonsCompat(){}
    public record Planes(float near,float far,float renderDistance){}
    public static boolean loaded(){return LOADED;}
    public static boolean renderingEnabled(){return LOADED&&DistantHorizonsBridge.renderingEnabled();}
    /** Iris's standard DH macros. Packs select their DH programs, properties and composites with them. */
    public static String macros(){
        // Offline translation tests select the DH program set without a running DH.
        if(!renderingEnabled()&&!Boolean.getBoolean("lumen.distantHorizonsMacros"))return "";
        var result=new StringBuilder("#define DISTANT_HORIZONS\n");
        for(int i=0;i<MATERIALS.length;i++)result.append("#define DH_BLOCK_").append(MATERIALS[i]).append(' ').append(i).append('\n');
        return result.toString();
    }
    /** dhNearPlane, dhFarPlane and dhRenderDistance in blocks, or null while DH is not rendering. */
    public static Planes planes(float partialTick){return renderingEnabled()?DistantHorizonsBridge.planes(partialTick):null;}
}
