package org.enyo.lumen.client.pack;
import java.io.IOException;
import java.util.*;
/** Original resource names retain their stage-specific properties overrides. */
public final class LegacyProgramInputs {
    // Interpolating depth invents surfaces between unrelated pixels. Color
    // buffers retain linear filtering for authored temporal reconstruction.
    static boolean linear(String source) {
        return !Set.of("SceneDepth", "OpaqueDepth", "WorldDepth", "DistantDepth", "DistantOpaqueDepth").contains(source);
    }
    /** Depth sources any original program may sample, besides render targets and shadow maps. */
    static final Set<String> DEPTHS=Set.of("SceneDepth","OpaqueDepth","WorldDepth","DistantDepth","DistantOpaqueDepth","DistantDepthEmpty");
    private LegacyProgramInputs(){}
    public static String fullscreenSource(String name,String type){
        // These undeclared texture-unit bindings use unit zero in Iris's
        // composite renderer, where the default texture is colortex0.
        if(Set.of("gtexture","texture","lumen_legacyTexture","tex").contains(name))return "colortex0";
        return source(name,type);
    }
    public static String source(String name,String type){
        return switch(name){
            case "gcolor"->"colortex0";case "gdepth"->"colortex1";case "gnormal"->"colortex2";case "composite"->"colortex3";
            case "gaux1"->"colortex4";case "gaux2"->"colortex5";case "gaux3"->"colortex6";case "gaux4"->"colortex7";
            case "depthtex0","gdepthtex"->"SceneDepth";case "depthtex1"->"OpaqueDepth";case "depthtex2"->"WorldDepth";
            case "vxDepthTexOpaque","vxDepthTexTranslucent","vxDepthTexTrans"->"DistantDepthEmpty";
            // Iris: all LODs, then LODs before the DH water pass.
            case "dhDepthTex","dhDepthTex0"->"DistantDepth";case "dhDepthTex1"->"DistantOpaqueDepth";
            case "shadow","watershadow","shadowtex0"->type.equals("sampler2DShadow")?"ShadowDepthCompare":"ShadowDepth";
            case "shadowtex1"->type.equals("sampler2DShadow")?"ShadowOpaqueDepthCompare":"ShadowOpaqueDepth";
            case "shadowtex0HW"->"ShadowDepthCompare";case "shadowtex1HW"->"ShadowOpaqueDepthCompare";
            case "shadowcolor","shadowcolor0"->"ShadowColor0";case "shadowcolor1"->"ShadowColor1";
            case "normals"->"NormalAtlas";case "specular"->"SpecularAtlas";
            case "lightmap"->"Lightmap";
            case "gtexture","texture","lumen_legacyTexture","tex"->"BlockAtlas";
            default->name.matches("colorimg(?:[0-9]|[12][0-9]|3[01])")?name.replace("colorimg","colortex"):name.matches("shadowcolor(?:img)?[0-7]")?"ShadowColor"+name.charAt(name.length()-1):name;
        };
    }
    static Map<String,Map<String,NativeShaderPack.Input>> geometry(LegacyPack pack,ShaderPackRepository.SourceReader reader,
            Map<String,NativeShaderPack.Target> targets,Map<String,NativeShaderPack.Texture> textures)throws IOException{
        var result=new LinkedHashMap<String,Map<String,NativeShaderPack.Input>>();
        for(var entry:pack.programs().entrySet()){
            String file=entry.getKey();if(!file.startsWith("gbuffers_")&&!file.startsWith("shadow_")&&!file.startsWith("shadow.")&&!file.startsWith("dh_"))continue;
            if(file.endsWith(".csh"))continue;String name=file.substring(0,file.length()-4);
            var inputs=result.computeIfAbsent(name,ignored->new LinkedHashMap<>());
            for(var sampler:entry.getValue().samplers().entrySet()){
                String key=sampler.getKey();
                if(pack.properties().containsKey("image."+key)||LegacyResources.samplers(pack.properties()).containsKey(key))continue;
                String texture=LegacyTextureInputs.override(pack,name,key,sampler.getValue());
                if(texture==null&&key.equals("noisetex")){inputs.put(key,LegacyResources.noise(pack,textures));continue;}
                if(texture==null&&Set.of("gtexture","texture","lumen_legacyTexture","tex","lightmap","normals","specular").contains(key))continue;
                if(texture!=null){
                    inputs.put(key,LegacyTextureInputs.load("legacy_"+name+"_"+key,texture,reader,textures));
                }else{
                    if(sampler.getValue().matches("[iu]?sampler[13]D")){inputs.put(key,LegacyTextureInputs.empty(sampler.getValue(),textures));continue;}
                    if(!Set.of("sampler2D","sampler2DShadow","isampler2D","usampler2D").contains(sampler.getValue()))throw new IOException(name+": unsupported geometry sampler "+key);
                    String source=source(key,sampler.getValue());
                    if(!targets.containsKey(source)&&!DEPTHS.contains(source)&&!source.startsWith("Shadow"))throw new IOException(name+": unknown geometry resource "+key);
                    inputs.put(key,new NativeShaderPack.Input(source,linear(source)&&!sampler.getValue().startsWith("isampler")&&!sampler.getValue().startsWith("usampler")));
                }
            }
        }return result;
    }
}
