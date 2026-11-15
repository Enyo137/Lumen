package org.enyo.lumen.client.render;

/** Vertex-stage rejection; spare material bits are ignored by Sodium's original material decoder. */
public final class VegetationCulling {
    private VegetationCulling() {}
    public static String nativeVertex(String source) {
        int distance=VegetationOptions.distance;
        if(distance==0 || source==null || source.contains("lumen_plantCull") || !source.contains("_vert_init();") || !source.contains("u_RegionOffset"))return source;
        if(!source.contains("_get_draw_translation("))return source;
        String rejection=reject("(_vert_position+u_RegionOffset+_get_draw_translation(_draw_id)"+TerrainProgram.sodiumCameraOffset(source)+")",distance).replace("gl_Position=vec4(0);","{gl_Position=vec4(0);return;}");
        return source.replace("_vert_init();","_vert_init();/*LUMEN_PLANT_NATIVE_BEGIN*/"+rejection+"/*LUMEN_PLANT_NATIVE_END*/");
    }
    /** Pack adapters must decode complete native attributes before running authored vertex work. */
    public static String withoutNativeRejection(String source){
        return source.replaceAll("(?s)/\\*LUMEN_PLANT_NATIVE_BEGIN\\*/.*?/\\*LUMEN_PLANT_NATIVE_END\\*/","");
    }
    /** A single unsupported emitter disables both visible and shadow plant culling for the pack. */
    public static boolean compatibleStages(java.util.Collection<String> programs){
        return programs.stream().noneMatch(name->name.endsWith(".gsh")||name.endsWith(".tcs")||name.endsWith(".tes"));
    }
    public static String legacyVertex(String source,boolean shadow,boolean extended) {
        int distance=VegetationOptions.distance;
        if(distance==0 || extended || !source.contains("LumenTerrainPosition") || !source.contains("_material_params"))return source;
        // Shadow programs use
        // the undeformed camera-relative terrain position too, never shadow clip coordinates.
        int end=source.lastIndexOf('}');
        return source.substring(0,end)+reject("LumenTerrainPosition",distance)+source.substring(end);
    }
    private static String reject(String position,int distance) {
        // A per-block hash spreads removal over 16 blocks. No frame-dependent noise or rebuilds.
        return "\nif((_material_params&128u)!=0u){float lumen_plantCullLimit="+distance+".0+float((_material_params>>3u)&15u)*(16.0/15.0);if(dot("+position+","+position+")>lumen_plantCullLimit*lumen_plantCullLimit)gl_Position=vec4(0);}\n";
    }
}
