package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.util.*;
import org.enyo.lumen.client.render.GeometryStage;

/** Original program fallback and attachment ownership shared by the live draw factories. */
public final class LegacyDrawPrograms {
    public static int renderStage(GeometryStage stage){return switch(stage){
        case ENTITY,ENTITY_TRANSLUCENT,ENTITY_GLOWING,ITEM,EYES,GLINT,LIGHTNING->11;
        case BLOCK_ENTITY,BLOCK_ENTITY_TRANSLUCENT,BEACON->12;
        case HAND->16;case HAND_TRANSLUCENT->23;case PARTICLE,PARTICLE_TRANSLUCENT->19;case CLOUD->20;case LINE->15;
        case WEATHER->21;case DAMAGED_BLOCK->13;case DISTANT->8;
        case SKY_BASIC->1;case SKY_TEXTURED->3;
    };}
    /** Iris {@code renderStage} phase ID for each vanilla sky render-pass label, or -1 if not a sky pass. */
    public static int skyRenderStage(String label){return switch(label){
        case "Sky disc","End sky"->1;
        case "Sunrise sunset"->2;
        case "End flash"->3;
        case "Sky sun"->4;
        case "Sky moon"->5;
        case "Stars"->6;
        case "Sky dark"->7;
        default->-1;
    };}
    private LegacyDrawPrograms(){}
    public static String defaultAlphaTest(String name){return switch(name){
        case "shadow","shadow_solid","shadow_cutout","shadow_entities","shadow_block","shadow_lightning","gbuffers_terrain","gbuffers_terrain_solid","gbuffers_terrain_cutout","gbuffers_particles","gbuffers_particles_translucent","gbuffers_item","gbuffers_entities_glowing","gbuffers_block","gbuffers_block_translucent","gbuffers_entities","gbuffers_entities_translucent","gbuffers_hand","gbuffers_textured","gbuffers_textured_lit","gbuffers_weather","gbuffers_damagedblock"->"GREATER 0.1";
        case "shadow_water","gbuffers_water","gbuffers_hand_water","gbuffers_spidereyes","gbuffers_beaconbeam"->"GREATER 0.0001";
        default->"off";
    };}
    public static String select(LegacyPack pack,String name){
        var visited=new HashSet<String>();
        while(name!=null&&visited.add(name)){
            if(pack.programs().containsKey(name+".vsh")&&pack.programs().containsKey(name+".fsh")&&!"false".equals(pack.properties().get("program."+name+".enabled")))return name;
            name=switch(name){
                case "gbuffers_terrain_solid","gbuffers_terrain_cutout"->"gbuffers_terrain";
                case "gbuffers_item","gbuffers_entities_glowing"->"gbuffers_entities";
                case "gbuffers_particles_translucent"->"gbuffers_particles";
                case "gbuffers_particles"->"gbuffers_textured_lit";
                case "gbuffers_line","gbuffers_lightning"->"gbuffers_basic";
                case "shadow_solid","shadow_cutout","shadow_water","shadow_entities","shadow_block","shadow_lightning"->"shadow";
                case "gbuffers_water"->"gbuffers_terrain";
                case "gbuffers_terrain","gbuffers_entities","gbuffers_hand","gbuffers_weather"->"gbuffers_textured_lit";
                case "gbuffers_entities_translucent","gbuffers_block","gbuffers_spidereyes","gbuffers_beaconbeam"->"gbuffers_entities";
                case "gbuffers_hand_water"->"gbuffers_hand";
                case "gbuffers_block_translucent"->"gbuffers_block";
                case "gbuffers_damagedblock"->"gbuffers_terrain";
                case "gbuffers_textured_lit","gbuffers_clouds","gbuffers_armor_glint","gbuffers_skytextured"->"gbuffers_textured";
                case "gbuffers_textured","gbuffers_skybasic"->"gbuffers_basic";
                default->null;
            };
        }return null;
    }
    public static String geometry(LegacyPack pack,GeometryStage stage){return select(pack,switch(stage){
        case ENTITY->"gbuffers_entities";case ENTITY_TRANSLUCENT->"gbuffers_entities_translucent";
        case ENTITY_GLOWING->"gbuffers_entities_glowing";case ITEM->"gbuffers_item";case LINE->"gbuffers_line";case PARTICLE_TRANSLUCENT->"gbuffers_particles_translucent";
        case BLOCK_ENTITY->"gbuffers_block";case BLOCK_ENTITY_TRANSLUCENT->"gbuffers_block_translucent";
        case HAND->"gbuffers_hand";case HAND_TRANSLUCENT->"gbuffers_hand_water";
        case PARTICLE->"gbuffers_particles";case CLOUD->"gbuffers_clouds";case WEATHER->"gbuffers_weather";
        case GLINT->"gbuffers_armor_glint";case DAMAGED_BLOCK->"gbuffers_damagedblock";case EYES->"gbuffers_spidereyes";
        case BEACON->"gbuffers_beaconbeam";case LIGHTNING->"gbuffers_lightning";case DISTANT->"gbuffers_terrain";
        case SKY_BASIC->"gbuffers_skybasic";case SKY_TEXTURED->"gbuffers_skytextured";
    });}
    public static List<String> outputs(LegacyPack pack,Collection<String> programs)throws IOException{
        var indices=new TreeSet<Integer>();
        for(String name:programs)if(name!=null)indices.addAll(pack.programs().get(name+".fsh").drawBuffers());
        if(indices.size()>8||indices.stream().anyMatch(i->i<0||i>31))throw new IOException("Original geometry exceeds eight attachments or thirty-two logical targets: "+indices);
        return indices.stream().map(i->"colortex"+i).toList();
    }
    public static NativeShaderPack.Terrain terrain(LegacyPack pack)throws IOException{
        String solid=select(pack,"gbuffers_terrain_solid"),cutout=select(pack,"gbuffers_terrain_cutout"),water=select(pack,"gbuffers_water");if(solid==null)return null;
        var all=new TreeSet<String>(terrainOutputs(pack,false));all.addAll(terrainOutputs(pack,true));
        return new NativeShaderPack.Terrain(pack.programs().get(solid+".fsh").source(),List.copyOf(all),Set.of("solid","cutout","translucent"));
    }
    /** Opaque layers share a pass; water has its own pass and attachment list. */
    public static List<String> terrainOutputs(LegacyPack pack,boolean translucent)throws IOException{
        return outputs(pack,translucent?Arrays.asList(select(pack,"gbuffers_water")):Arrays.asList(select(pack,"gbuffers_terrain_solid"),select(pack,"gbuffers_terrain_cutout")));
    }
    public static String shadowProgram(LegacyPack pack,String stage,boolean translucent,boolean cutout){return select(pack,stage.equals("terrain")?(translucent?"shadow_water":cutout?"shadow_cutout":"shadow_solid"):stage.equals("entities")?"shadow_entities":"shadow_block");}
    public static Map<String,NativeShaderPack.Geometry> geometry(LegacyPack pack)throws IOException{
        var result=new LinkedHashMap<String,NativeShaderPack.Geometry>();
        // PreparedRenderType owns a pass for each draw. Logical targets need only
        // fit the selected program, not the union of every entity and sky program.
        for(var stage:GeometryStage.values())if(stage!=GeometryStage.DISTANT){String name=geometry(pack,stage);if(name!=null)result.put(stage.key,new NativeShaderPack.Geometry(pack.programs().get(name+".fsh").source(),outputs(pack,List.of(name))));}
        return result;
    }
    public static Map<String,String> directives(LegacyPack pack){
        var values=new TreeMap<String,String>();new TreeMap<>(pack.programs()).values().forEach(program->program.directives().forEach((name,value)->{
            if(name.endsWith("MipmapEnabled"))values.merge(name,value,(a,b)->a.equals("true")||b.equals("true")?"true":"false");else values.put(name,value);
        }));return values;
    }
    public static NativeShaderPack.Shadow shadow(LegacyPack pack)throws IOException{
        if(!pack.programs().containsKey("shadow.vsh")||!pack.programs().containsKey("shadow.fsh"))return null;
        var values=directives(pack);int resolution=integer(values,"shadowMapResolution",1024);float distance=number(values,"shadowDistance",160);
        if(resolution<16||resolution>8192||distance<=0||distance>4096)throw new IOException("Invalid original shadow resolution/distance");
        int count=2;for(var entry:pack.programs().entrySet())if((entry.getKey().equals("shadow.fsh")||entry.getKey().startsWith("shadow_"))&&entry.getKey().endsWith(".fsh"))for(int i:entry.getValue().drawBuffers())count=Math.max(count,i+1);
        for(var program:pack.programs().values())for(String name:program.samplers().keySet())if(name.matches("shadowcolor(?:img)?[0-7]"))count=Math.max(count,name.charAt(name.length()-1)-'0'+1);
        if(count>8)throw new IOException("Too many shadow color attachments");var colors=new ArrayList<NativeShaderPack.ShadowColor>();
        for(int i=0;i<count;i++)colors.add(new NativeShaderPack.ShadowColor(format(values.getOrDefault("shadowcolor"+i+"Format","RGBA8")),clear(values,"shadowcolor"+i,List.of(1f,1f,1f,1f)),Boolean.parseBoolean(values.getOrDefault("shadowcolor"+i+"MipmapEnabled","false")),!values.getOrDefault("shadowcolor"+i+"Clear","true").equals("false")));
        return new NativeShaderPack.Shadow(resolution,distance,0,0,0,flag(pack,"shadowTerrain",true),flag(pack,"shadowTranslucent",true),flag(pack,"shadowEntities",true),flag(pack,"shadowBlockEntities",true),flag(pack,"shadowPlayer",true),true,
            Boolean.parseBoolean(values.getOrDefault("shadowtex0Mipmap","false")),number(values,"sunPathRotation",0),0.1f,distance*4,number(values,"shadowMapFov",0),number(values,"shadowIntervalSize",2),1,colors,Map.of());
    }
    private static boolean flag(LegacyPack pack,String name,boolean fallback){return Boolean.parseBoolean(pack.properties().getOrDefault(name,Boolean.toString(fallback)));}
    static int integer(Map<String,String> values,String key,int fallback){return (int)number(values,key,fallback);}
    static float number(Map<String,String> values,String key,float fallback){return Float.parseFloat(values.getOrDefault(key,Float.toString(fallback)).replaceAll("\\s+","").replaceAll("[fF]$",""));}
    public static String format(String format)throws IOException{
        var normalized=java.util.regex.Pattern.compile("(R|RG|RGB|RGBA)(8|16|32)(_SNORM|UI|I|F)?").matcher(format);
        if(normalized.matches()){
            String channels=normalized.group(1).equals("RGB")?"RGBA":normalized.group(1),bits=normalized.group(2),suffix=normalized.group(3);
            String kind=suffix==null?"UNORM":switch(suffix){case "_SNORM"->"SNORM";case "UI"->"UINT";case "I"->"SINT";case "F"->"FLOAT";default->throw new IOException(format);};
            String nativeFormat=channels+bits+"_"+kind;
            try{com.mojang.blaze3d.GpuFormat.valueOf(nativeFormat);return nativeFormat;}catch(IllegalArgumentException e){throw new IOException("Unsupported legacy buffer format: "+format,e);}
        }
        return switch(format){
        case "RGBA2","RGBA4","RGB4","RGB5","RGB565","RGB5_A1","R3_G3_B2"->"RGBA8_UNORM";
        case "RGB10_A2"->"RGB10A2_UNORM";case "RGB10_A2UI"->"RGB10A2_UINT";
        case "RGBA","RGB","RGBA8","RGB8"->"RGBA8_UNORM";case "RGBA16","RGB16"->"RGBA16_UNORM";case "RGBA16F","RGB16F"->"RGBA16_FLOAT";case "RGBA32F","RGB32F"->"RGBA32_FLOAT";
        case "R11F_G11F_B10F"->"RG11B10_FLOAT";case "R16F"->"R16_FLOAT";case "RG16F"->"RG16_FLOAT";case "R32F"->"R32_FLOAT";case "RG32F"->"RG32_FLOAT";default->throw new IOException("Unsupported legacy buffer format: "+format);};}
    public static List<Float> clear(Map<String,String> values,String name,List<Float> fallback)throws IOException{
        String value=values.get(name+"ClearColor");if(value==null)return fallback;
        String[] parts=value.replaceFirst("^vec4\\s*\\(","").replaceFirst("\\)\\s*$","").split(",");
        try{if(parts.length==1){float n=Float.parseFloat(parts[0].strip());return List.of(n,n,n,n);}if(parts.length!=4)throw new IllegalArgumentException();
            var result=new ArrayList<Float>();for(String p:parts){float n=Float.parseFloat(p.strip());if(!Float.isFinite(n))throw new IllegalArgumentException();result.add(n);}return result;
        }catch(IllegalArgumentException e){throw new IOException("Invalid clear color "+name+": "+value,e);}
    }
}
