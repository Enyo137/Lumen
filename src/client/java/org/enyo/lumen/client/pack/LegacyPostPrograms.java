package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/** First runnable compatibility path: original fullscreen/postprocessing programs. */
public final class LegacyPostPrograms {
    // Iris's fullscreen vertices occupy 0..1; ftransform applies this projection.
    private static final String FULLSCREEN_PROJECTION="mat4(vec4(2,0,0,0),vec4(0,2,0,0),vec4(0),vec4(-1,-1,0,1))";
    private static final Pattern SAMPLER_DECLARATION=Pattern.compile("\\b(?:layout\\s*+\\([^)]*+\\)\\s*+)?(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s++)*uniform\\s++(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s++)*\\w*(?:sampler|image)\\w*\\s++[^;{}]++;");
    private static final Pattern IDENTIFIER=Pattern.compile("\\b[A-Za-z_][A-Za-z_0-9]*\\b");
    private static final String VERTEX="""
        #version 450
        out vec2 texcoord;
        void main(){vec2 p=vec2(float(gl_VertexIndex==1||gl_VertexIndex==2),float(gl_VertexIndex>=2));texcoord=p;gl_Position=vec4(p*2-1,0,1);}
        """;
    private static final String COPY="""
        #version 450
        in vec2 texcoord;layout(location=0) out vec4 color;uniform sampler2D Source;
        void main(){color=texture(Source,texcoord);}
        """;
    private static final String ABI="""
        layout(std140) uniform LumenFrame { vec2 resolution; float elapsedSeconds; float reserved; } lumenLegacyFrame;
        layout(std140) uniform LumenPass { vec4 outputInfo; vec4 passInfo; } lumenLegacyPass;
        layout(std140) uniform LumenCamera {
            mat4 projection;mat4 inverseProjection;mat4 viewRotation;mat4 inverseViewRotation;
            mat4 previousProjection;mat4 previousViewRotation;
            vec4 cameraPosition;vec4 previousCameraPosition;vec4 cameraPositionHigh;vec4 cameraPositionLow;vec4 cameraDeltaAndHistory;vec4 jitterAndPrevious;
        } lumenLegacyCamera;
        layout(std140) uniform LumenWorld {
            vec4 clocks;vec4 atmosphere;vec4 skyAngles;vec4 skyColor;vec4 fogColor;vec4 fogDistances;vec4 sunDirection;vec4 environment;
        } lumenLegacyWorld;
        mat4 lumen_legacyProjection(mat4 nativeProjection){mat4 conversion=mat4(1);conversion[2][2]=-2;conversion[3][2]=1;return conversion*nativeProjection;}
        """;
    static void graph(LegacyPack legacy,ShaderPackRepository.SourceReader reader,Map<String,NativeShaderPack.Target> targets,Map<String,NativeShaderPack.Texture> textures,List<NativeShaderPack.Pass> passes,Map<String,String> options)throws IOException {
        var ordered=new ArrayList<String>();
        for(String kind:List.of("setup","begin","prepare","shadowcomp","deferred","composite"))for(int i=0;i<100;i++){
            String program=kind+(i==0?"":i);if(legacy.programs().containsKey(program+".csh"))ordered.add(program);
            for(char suffix='a';suffix<='z';suffix++){String sub=program+"_"+suffix;if(legacy.programs().containsKey(sub+".csh"))ordered.add(sub);}
            if(legacy.programs().containsKey(program+".fsh"))ordered.add(program+"$fragment");
        }
        ordered.add("final");
        var directives=LegacyDrawPrograms.directives(legacy);
        boolean legacyDepthColor=legacy.programs().values().stream().anyMatch(program->program.samplers().containsKey("gdepth"));
        for(int i=0;i<32;i++){
            String key="colortex"+i;String format=directives.getOrDefault(key+"Format","RGBA8");
            if(i==1&&legacyDepthColor&&(!directives.containsKey(key+"Format")||format.equals("RGBA")))format="RGBA32F";
            String nativeFormat=LegacyDrawPrograms.format(format);
            boolean persistent=directives.getOrDefault(key+"Clear","true").equals("false");
            boolean mipmaps=directives.getOrDefault(key+"MipmapEnabled","false").equals("true");
            int width=0,height=0;float scale=1,heightScale=1;String size=legacy.properties().get("size.buffer."+key);
            if(size!=null){String[] dimensions=size.strip().split("\\s+");if(dimensions.length!=2)throw new IOException("Invalid buffer size: "+key);
                try{if(dimensions[0].contains(".")||dimensions[1].contains(".")){scale=Float.parseFloat(dimensions[0]);heightScale=Float.parseFloat(dimensions[1]);if(!Float.isFinite(scale+heightScale)||scale<=0||scale>4||heightScale<=0||heightScale>4)throw new IllegalArgumentException("Invalid relative scales");}
                    else{width=Integer.parseInt(dimensions[0]);height=Integer.parseInt(dimensions[1]);if(width<1||height<1||width>16384||height>16384)throw new IllegalArgumentException("Invalid absolute size");}}
                catch(IllegalArgumentException e){throw new IOException("Invalid buffer size: "+key+" "+size,e);}
            }
            targets.put(key,new NativeShaderPack.Target(nativeFormat,scale,width,height,false,persistent,mipmaps,LegacyDrawPrograms.clear(directives,key,i==1?List.of(1f,1f,1f,1f):List.of(0f,0f,0f,i==0?1f:0f)),heightScale));
        }
        // Iris's SDR final pass writes to the normalized presentation framebuffer.
        targets.put("legacyFinal",new NativeShaderPack.Target("RGBA8_UNORM",1,0,0,false,false,false,List.of(0f,0f,0f,1f)));
        if(legacy.programs().keySet().stream().noneMatch(name->name.startsWith("gbuffers_")))passes.add(new NativeShaderPack.Pass("legacyScene",VERTEX,COPY,List.of("colortex0"),Map.of("Source",new NativeShaderPack.Input("SceneColor",false))));
        for(String entry:ordered){
            boolean fragmentOnly=entry.endsWith("$fragment");String name=fragmentOnly?entry.substring(0,entry.length()-9):entry;
            String stage=stage(name);
            String enabled=legacy.properties().get("program."+name+".enabled");
            if(enabled!=null){
                try{var expression=new LegacyExpressions(Map.of("uniform.bool.enabled",enabled));
                    if(expression.evaluate(key->{String value=options.get(key);if(value==null)throw new IllegalArgumentException("Unknown program condition: "+key);return Double.parseDouble(value);},0,true).get("enabled")==0)continue;
                }catch(IllegalArgumentException e){throw new IOException(name+": "+e.getMessage(),e);}
            }
            var fragment=fragmentOnly||name.equals("final")?legacy.programs().get(name+".fsh"):null;var vertex=legacy.programs().get(name+".vsh");
            var compute=fragmentOnly?null:legacy.programs().get(name+".csh");
            if(name.equals("final")&&fragment==null){passes.add(new NativeShaderPack.Pass("final",VERTEX,COPY,List.of("legacyFinal"),Map.of("Source",new NativeShaderPack.Input("colortex0",true)),null,stage));continue;}
            var expressions=new LegacyExpressions(legacy.properties());
            if(compute!=null){
                String c=bridge(compute,false,expressions);c=computeBindings(c);
                var groups=Pattern.compile("const\\s+ivec3\\s+workGroups\\s*=\\s*ivec3\\s*\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)").matcher(c);
                boolean fixed=groups.find();
                var sizes=fixed?List.of(Integer.parseInt(groups.group(1)),Integer.parseInt(groups.group(2)),Integer.parseInt(groups.group(3))):List.of(1,1,1);
                var scale=new ArrayList<Float>();
                if(!fixed){
                    var relative=Pattern.compile("const\\s+vec2\\s+workGroupsRender\\s*=\\s*vec2\\s*\\(\\s*([0-9.eE+\\-]+)[fF]?\\s*(?:,\\s*([0-9.eE+\\-]+)[fF]?\\s*)?\\)").matcher(c);
                    float x=1,y=1;if(relative.find()){x=Float.parseFloat(relative.group(1));y=relative.group(2)==null?x:Float.parseFloat(relative.group(2));}
                    if(!Float.isFinite(x)||!Float.isFinite(y)||x<0||y<0)throw new IOException(name+": invalid workGroupsRender");
                    scale.add(x);scale.add(y);
                }
                var images=LegacyResources.images(legacy.properties(),legacy.programs());
                var reads=new HashSet<>(images.keySet());var writes=new HashSet<String>();
                for(String image:images.keySet())if(Pattern.compile("\\bimage(?:Store|Atomic\\w+)\\s*\\(\\s*"+Pattern.quote(image)+"\\b").matcher(compute.source()).find())writes.add(image);
                var computeInputs=new TreeMap<String,NativeShaderPack.Input>();
                var imageSamplers=LegacyResources.samplers(legacy.properties());
                for(var sampler:compute.samplers().entrySet()){
                    String key=sampler.getKey();if(images.containsKey(key)||imageSamplers.containsKey(key))continue;
                    String texture=overridden(passes,key,sampler.getValue())?null:LegacyTextureInputs.override(legacy,name,key,sampler.getValue());
                    if(texture!=null){computeInputs.put(key,LegacyTextureInputs.load("legacy_"+name+"_"+key,texture,reader,textures));continue;}
                    if(key.equals("noisetex")){computeInputs.put(key,LegacyResources.noise(legacy,textures));continue;}
                    if(sampler.getValue().matches("[iu]?sampler[13]D")){computeInputs.put(key,LegacyTextureInputs.empty(sampler.getValue(),textures));continue;}
                    String source=LegacyProgramInputs.fullscreenSource(key,sampler.getValue());
                    if(!targets.containsKey(source)&&!LegacyProgramInputs.DEPTHS.contains(source)&&!Set.of("NormalAtlas","SpecularAtlas","BlockAtlas","Lightmap").contains(source)&&!source.startsWith("Shadow"))throw new IOException(name+": unsupported compute resource "+key);
                    computeInputs.put(key,new NativeShaderPack.Input(source,LegacyProgramInputs.linear(source)&&!sampler.getValue().startsWith("isampler")&&!sampler.getValue().startsWith("usampler")));
                }
                passes.add(new NativeShaderPack.Pass(name+"_compute",null,null,List.of(),computeInputs,new NativeShaderPack.Compute(c,sizes,1,false,reads,writes,false,scale),stage));
            }
            if(fragment==null)continue;
            if(vertex==null)throw new IOException("Missing legacy vertex program: "+name+".vsh");
            String f=bridge(fragment,false,expressions),v=bridge(vertex,true,expressions);
            boolean extraStages=false;for(var extra:LegacyShaderCompiler.Stage.values())if(extra.intermediate()&&legacy.programs().containsKey(name+"."+extra.extension))extraStages=true;
            if(!extraStages)v=org.enyo.lumen.client.render.LegacyGeometryAdapter.pruneVaryings(v,f);
            var inputs=new LinkedHashMap<String,NativeShaderPack.Input>();
            var samplers=new TreeMap<>(vertex.samplers());samplers.putAll(fragment.samplers());
            for(var extra:LegacyShaderCompiler.Stage.values())if(extra.intermediate()){
                var program=legacy.programs().get(name+"."+extra.extension);if(program!=null)samplers.putAll(program.samplers());
            }
            for(var sampler:samplers.entrySet()){
                String key=sampler.getKey();
                if(legacy.properties().containsKey("image."+key)||LegacyResources.samplers(legacy.properties()).containsKey(key))continue;
                String texture=overridden(passes,key,sampler.getValue())?null:LegacyTextureInputs.override(legacy,name,key,sampler.getValue());
                if(texture==null&&key.equals("noisetex")){inputs.put(key,LegacyResources.noise(legacy,textures));continue;}
                if(texture!=null){
                    inputs.put(key,LegacyTextureInputs.load("legacy_"+name+"_"+key,texture,reader,textures));continue;
                }
                if(sampler.getValue().matches("[iu]?sampler[13]D")){inputs.put(key,LegacyTextureInputs.empty(sampler.getValue(),textures));continue;}
                if(!Set.of("sampler2D","sampler2DShadow","isampler2D","usampler2D").contains(sampler.getValue()))throw new IOException(name+": unsupported fullscreen sampler "+key+" ("+sampler.getValue()+")");
                String source=LegacyProgramInputs.fullscreenSource(key,sampler.getValue());
                if(!targets.containsKey(source)&&!LegacyProgramInputs.DEPTHS.contains(source)&&!Set.of("NormalAtlas","SpecularAtlas","BlockAtlas","Lightmap").contains(source)&&!source.startsWith("Shadow"))throw new IOException(name+": unsupported fullscreen resource "+key);
                inputs.put(key,new NativeShaderPack.Input(source,LegacyProgramInputs.linear(source)&&!sampler.getValue().startsWith("isampler")&&!sampler.getValue().startsWith("usampler")));
            }
            var outputs=name.equals("final")?List.of("legacyFinal"):fragment.drawBuffers().stream().map(i->"colortex"+i).toList();
            if(outputs.isEmpty()){targets.putIfAbsent("legacyNoOutput",target());outputs=List.of("legacyNoOutput");}
            if(outputs.size()>8||outputs.stream().distinct().count()!=outputs.size()||outputs.stream().anyMatch(out->!targets.containsKey(out)))throw new IOException(name+": invalid DRAWBUFFERS "+fragment.drawBuffers());
            passes.add(new NativeShaderPack.Pass(name,v,f,outputs,inputs,null,stage));
        }
        var used=new HashSet<String>();used.add("legacyFinal");
        for(var pass:passes){used.addAll(pass.outputs());pass.inputs().values().forEach(input->used.add(input.source()));}
        legacy.programs().entrySet().stream().filter(entry->(entry.getKey().startsWith("gbuffers_")||entry.getKey().startsWith("dh_"))&&entry.getKey().endsWith(".fsh")).forEach(entry->entry.getValue().drawBuffers().forEach(index->used.add("colortex"+index)));
        legacy.programs().entrySet().stream().filter(entry->entry.getKey().startsWith("gbuffers_")||entry.getKey().startsWith("dh_")||entry.getKey().startsWith("shadow.")||entry.getKey().startsWith("shadow_")).forEach(entry->entry.getValue().samplers().forEach((name,type)->used.add(LegacyProgramInputs.source(name,type))));
        directives.keySet().stream().filter(key->key.startsWith("colortex")).forEach(key->{var m=Pattern.compile("^colortex\\d+").matcher(key);if(m.find())used.add(m.group());});
        legacy.properties().keySet().stream().filter(key->key.startsWith("flip.")).forEach(key->used.add(key.substring(key.lastIndexOf('.')+1)));
        targets.keySet().removeIf(key->!used.contains(key));
    }
    static String stage(String name){
        if(name.startsWith("setup"))return "setup";
        if(name.startsWith("begin"))return "begin";
        if(name.startsWith("prepare"))return "prepare";
        if(name.startsWith("shadowcomp"))return "shadow";
        if(name.startsWith("deferred"))return "deferred";
        return "post";
    }
    private static String computeBindings(String source){
        var names=List.of("LumenFrame","LumenPass","LumenCamera","LumenWorld","LumenShadow","LumenEnvironment","LumenCustom","LumenLegacyFrame");
        for(int i=0;i<names.size();i++)source=source.replace("layout(std140) uniform "+names.get(i),"layout(std140,set=0,binding="+i+") uniform "+names.get(i));
        return source;
    }
    private static NativeShaderPack.Target target(){return new NativeShaderPack.Target("RGBA16_FLOAT",1,0,0,false,false,false,List.of(0f,0f,0f,1f));}
    private static String bridge(LegacyShaderCompiler.Program program,boolean vertex,LegacyExpressions expressions)throws IOException {
        return bridge(program,vertex,expressions,Map.of(),true);
    }
    /**
     * Iris stops applying a texture.&lt;stage&gt;.colortexN override once an earlier post pass has
     * written that buffer. Bliss binds blue noise to colortex6 for its early composites, then
     * writes bloom into colortex6 and reads it back in composite8-10; overriding those reads
     * fed red/green noise into the bloom and tinted every dark scene olive.
     */
    static boolean overridden(List<NativeShaderPack.Pass> earlier,String sampler,String type){
        // Matches Iris's CustomTextureSamplerInterceptor (deactivatedOverrides = colortexN/legacy names
        // flipped at least once). Only 2D samplers can read the buffer, so 1D/3D overrides that reuse a
        // colortex name (Photon's 3D noise as colortex0) keep their texture.
        if(!type.matches("[iu]?sampler2D"))return false;
        String source=LegacyProgramInputs.fullscreenSource(sampler,type);
        if(source==null||!source.startsWith("colortex"))return false;
        for(var pass:earlier)if(!pass.name().equals("legacyScene")&&pass.outputs().contains(source))return true;
        return false;
    }
    public static String bridge(LegacyShaderCompiler.Program program,boolean vertex,LegacyExpressions expressions,Map<String,String> additionalAliases,boolean fullscreen)throws IOException {
        var aliases=new HashMap<>(Map.ofEntries(
            Map.entry("viewWidth","lumenLegacyFrame.resolution.x"),Map.entry("viewHeight","lumenLegacyFrame.resolution.y"),Map.entry("aspectRatio","(lumenLegacyFrame.resolution.x/lumenLegacyFrame.resolution.y)"),
            Map.entry("frameTimeCounter","lumenLegacyFrame.elapsedSeconds"),Map.entry("frameCounter","int(lumenLegacyPass.passInfo.y)"),Map.entry("frameTime","lumenLegacyWorld.clocks.y"),
            Map.entry("worldTime","int(lumenLegacyWorld.clocks.z)"),Map.entry("worldDay","int(lumenLegacyWorld.clocks.w)"),Map.entry("moonPhase","int(lumenLegacyWorld.skyAngles.w)"),
            Map.entry("sunAngle","fract(lumenLegacyWorld.skyAngles.x/6.28318530718+0.25)"),
            Map.entry("shadowAngle","fract((cos(lumenLegacyWorld.skyAngles.x)>0.0?lumenLegacyWorld.skyAngles.x:lumenLegacyWorld.skyAngles.y)/6.28318530718+0.25)"),
            Map.entry("rainStrength","lumenLegacyWorld.atmosphere.x"),Map.entry("wetness","lumenLegacyWorld.atmosphere.z"),Map.entry("near","lumenLegacyWorld.environment.x"),Map.entry("far","lumenLegacyWorld.environment.y"),
            Map.entry("isEyeInWater","int(lumenLegacyWorld.environment.z)"),Map.entry("cameraPosition","lumenLegacyCamera.cameraPosition.xyz"),Map.entry("previousCameraPosition","lumenLegacyCamera.previousCameraPosition.xyz"),
            Map.entry("cameraPositionInt","ivec3(floor(lumenLegacyCamera.cameraPositionHigh.xyz+lumenLegacyCamera.cameraPositionLow.xyz))"),Map.entry("cameraPositionFract","fract(lumenLegacyCamera.cameraPositionLow.xyz)"),
            Map.entry("previousCameraPositionInt","ivec3(floor(lumenLegacyCamera.previousCameraPosition.xyz))"),Map.entry("previousCameraPositionFract","fract(lumenLegacyCamera.previousCameraPosition.xyz)"),
            Map.entry("eyePosition","lumenLegacyCamera.cameraPosition.xyz+lumenLegacyExtras.relativeEye.xyz"),
            Map.entry("playerPosition","lumenLegacyExtras.playerPosition.xyz"),Map.entry("renderStage","0"),
            Map.entry("entityColor","vec4(0)"),Map.entry("farPlane","lumenLegacyWorld.environment.y"),
            Map.entry("fogStart","min(lumenLegacyWorld.fogDistances.x,lumenLegacyWorld.fogDistances.z)"),
            Map.entry("fogEnd","min(lumenLegacyWorld.fogDistances.y,lumenLegacyWorld.fogDistances.w)"),
            Map.entry("bedrockLevel","int(lumenLegacyExtras.worldInfo.x)"),Map.entry("heightLimit","int(lumenLegacyExtras.worldInfo.y)"),
            Map.entry("logicalHeightLimit","int(lumenLegacyExtras.worldInfo.z)"),Map.entry("hasCeiling","(lumenLegacyExtras.worldInfo.w>0.5)"),
            Map.entry("atlasSize","ivec2(lumenLegacyExtras.playerState.yz)"),
            Map.entry("isRightHanded","(lumenLegacyExtras.playerState.w>0.5)"),
            Map.entry("redPrimary","vec2(0.64,0.33)"),Map.entry("greenPrimary","vec2(0.30,0.60)"),Map.entry("bluePrimary","vec2(0.15,0.06)"),Map.entry("whitePoint","vec2(0.3127,0.3290)"),
            Map.entry("currentColorSpace","0"),Map.entry("blendFunc","ivec4(0)"),
            Map.entry("textureMatrix","mat4(1)"),
            Map.entry("maxLuminance","100.0"),Map.entry("maxFrameLuminance","100.0"),Map.entry("minLuminance","0.0"),
            Map.entry("is_on_ground","((int(lumenLegacyExtras.playerState.x)&1)!=0)"),Map.entry("is_sneaking","((int(lumenLegacyExtras.playerState.x)&2)!=0)"),
            Map.entry("is_sprinting","((int(lumenLegacyExtras.playerState.x)&4)!=0)"),Map.entry("is_swimming","((int(lumenLegacyExtras.playerState.x)&8)!=0)"),
            Map.entry("is_invisible","((int(lumenLegacyExtras.playerState.x)&16)!=0)"),Map.entry("is_burning","((int(lumenLegacyExtras.playerState.x)&32)!=0)"),
            Map.entry("is_hurt","((int(lumenLegacyExtras.playerState.x)&64)!=0)"),Map.entry("is_alive","((int(lumenLegacyExtras.playerState.x)&128)!=0)"),
            // Native decoders have already applied the chunk translation to vaPosition.
            Map.entry("chunkOffset","vec3(0)"),
            Map.entry("screenBrightness","lumenLegacyExtras.userSettings.x"),Map.entry("hideGUI","(lumenLegacyExtras.userSettings.y>0.5)"),Map.entry("currentPlayerArmor","lumenLegacyExtras.userSettings.z"),
            Map.entry("velocity","length(lumenLegacyCamera.cameraDeltaAndHistory.xyz)"),
            Map.entry("playerMood","lumenLegacyExtras.userSettings.w"),
            Map.entry("currentPlayerHealth","lumenLegacyExtras.survivalResources.x"),Map.entry("maxPlayerHealth","lumenLegacyExtras.survivalResources.y"),
            Map.entry("currentPlayerHunger","lumenLegacyExtras.survivalResources.z"),Map.entry("maxPlayerHunger","20"),
            Map.entry("currentPlayerAir","lumenLegacyExtras.survivalResources.w"),Map.entry("maxPlayerAir","lumenLegacyExtras.playerFlags.x"),Map.entry("maxPlayerArmor","50"),
            Map.entry("firstPersonCamera","(lumenLegacyExtras.playerFlags.y>0.5)"),Map.entry("isSpectator","(lumenLegacyExtras.playerFlags.z>0.5)"),Map.entry("thunderStrength","lumenLegacyExtras.playerFlags.w"),
            // This optional Bliss input has no Iris binding and retains OpenGL's zero initialization.
            Map.entry("Moon_Weather_properties","vec4(0)"),
            Map.entry("blindness","clamp(lumenLegacyEnvironment.potionInfo.w,0.0,1.0)"),Map.entry("eyeBrightness","ivec2(lumenLegacyEnvironment.eyeBrightness.xy*240.0)"),
            Map.entry("skyColor","lumenLegacyWorld.skyColor.rgb"),Map.entry("fogColor","lumenLegacyWorld.fogColor.rgb"),
            Map.entry("lumen_legacyFog_color","lumenLegacyWorld.fogColor"),Map.entry("lumen_legacyFog_start","min(lumenLegacyWorld.fogDistances.x,lumenLegacyWorld.fogDistances.z)"),
            Map.entry("lumen_legacyFog_end","min(lumenLegacyWorld.fogDistances.y,lumenLegacyWorld.fogDistances.w)"),
            Map.entry("lumen_legacyFog_density","(lumenLegacyWorld.environment.z>0.5?0.1:0.0)"),
            Map.entry("lumen_legacyFog_scale","(1.0/max(min(lumenLegacyWorld.fogDistances.y,lumenLegacyWorld.fogDistances.w)-min(lumenLegacyWorld.fogDistances.x,lumenLegacyWorld.fogDistances.z),0.0001))"),
            Map.entry("nightVision","lumenLegacyExtras.vision.x"),Map.entry("darknessFactor","lumenLegacyExtras.vision.y"),Map.entry("centerDepthSmooth","lumenLegacyExtras.vision.z"),Map.entry("cloudHeight","lumenLegacyExtras.vision.w"),
            Map.entry("darknessLightFactor","lumenLegacyExtras.vision.y"),
            Map.entry("sunPosition","lumenLegacyExtras.sunAndAltitude.xyz"),Map.entry("eyeAltitude","lumenLegacyExtras.sunAndAltitude.w"),
            Map.entry("moonPosition","lumenLegacyExtras.moonPosition.xyz"),Map.entry("upPosition","(lumenLegacyCamera.viewRotation*vec4(0,100,0,0)).xyz"),
            Map.entry("shadowLightPosition","(cos(lumenLegacyWorld.skyAngles.x)>0.0?lumenLegacyExtras.sunAndAltitude.xyz:lumenLegacyExtras.moonPosition.xyz)"),
            Map.entry("endFlashPosition","lumenLegacyExtras.endFlash.xyz"),Map.entry("endFlashIntensity","lumenLegacyExtras.endFlash.w"),
            Map.entry("eyeBrightnessSmooth","ivec2(lumenLegacyEnvironment.eyeBrightness.zw*240.0)"),Map.entry("lightningBoltPosition","lumenLegacyEnvironment.lightningPosition"),
            Map.entry("heldItemId","int(lumenLegacyExtras.heldIds.x)"),Map.entry("heldItemId2","int(lumenLegacyExtras.heldIds.y)"),
            Map.entry("entityId","-1"),Map.entry("blockEntityId","-1"),Map.entry("currentRenderedItemId","-1"),
            Map.entry("heldBlockLightValue","int(lumenLegacyEnvironment.heldItems.z)"),Map.entry("heldBlockLightValue2","int(lumenLegacyEnvironment.heldItems.w)"),Map.entry("relativeEyePosition","lumenLegacyExtras.relativeEye.xyz"),
            Map.entry("dhRenderDistance","lumenLegacyExtras.distantPlanes.z"),Map.entry("vxRenderDistance","0"),
            Map.entry("shadowModelView","lumenLegacyExtras.shadowView"),Map.entry("shadowModelViewInverse","lumenLegacyExtras.inverseShadowView"),Map.entry("shadowProjection","lumenLegacyExtras.shadowProjection"),Map.entry("shadowProjectionInverse","lumenLegacyExtras.inverseShadowProjection"),
            Map.entry("gbufferProjection","lumen_legacyProjection(lumenLegacyCamera.projection)"),Map.entry("gbufferProjectionInverse","inverse(lumen_legacyProjection(lumenLegacyCamera.projection))"),
            Map.entry("dhProjection","lumenLegacyExtras.dhProjection"),Map.entry("dhProjectionInverse","lumenLegacyExtras.dhProjectionInverse"),Map.entry("dhPreviousProjection","lumenLegacyExtras.dhPreviousProjection"),
            Map.entry("dhNearPlane","lumenLegacyExtras.distantPlanes.x"),Map.entry("dhFarPlane","lumenLegacyExtras.distantPlanes.y"),
            Map.entry("playerLookVector","lumenLegacyExtras.playerLook.xyz"),Map.entry("playerBodyVector","lumenLegacyExtras.playerBody.xyz"),
            Map.entry("cloudTime","lumenLegacyExtras.playerLook.w"),Map.entry("rainfall","lumenLegacyExtras.playerBody.w"),
            Map.entry("biome","int(lumenLegacyExtras.biomeInputs.x)"),Map.entry("biome_category","int(lumenLegacyExtras.biomeInputs.y)"),
            Map.entry("biome_precipitation","int(lumenLegacyExtras.biomeInputs.z)"),Map.entry("temperature","lumenLegacyExtras.biomeInputs.w"),
            // Modern fog is always linear; Iris reports GL_LINEAR.
            Map.entry("fogMode","9729"),
            Map.entry("modelViewMatrix","lumenLegacyCamera.viewRotation"),Map.entry("projectionMatrix","lumen_legacyProjection(lumenLegacyCamera.projection)"),Map.entry("modelViewMatrixInverse","lumenLegacyCamera.inverseViewRotation"),Map.entry("projectionMatrixInverse","inverse(lumen_legacyProjection(lumenLegacyCamera.projection))"),
            Map.entry("gbufferPreviousProjection","lumen_legacyProjection(lumenLegacyCamera.previousProjection)"),Map.entry("gbufferModelView","lumenLegacyCamera.viewRotation"),
            Map.entry("gbufferModelViewInverse","lumenLegacyCamera.inverseViewRotation"),Map.entry("gbufferPreviousModelView","lumenLegacyCamera.previousViewRotation"),
            Map.entry("lumen_gl_ModelViewProjectionMatrix","mat4(1)"),Map.entry("lumen_gl_ModelViewMatrix","mat4(1)"),Map.entry("lumen_gl_ProjectionMatrix","mat4(1)"),Map.entry("lumen_gl_NormalMatrix","mat3(1)")
        ));
        if(fullscreen){
            aliases.put("lumen_gl_ModelViewProjectionMatrix",FULLSCREEN_PROJECTION);
            aliases.put("lumen_gl_ProjectionMatrix",FULLSCREEN_PROJECTION);
        }
        aliases.putAll(additionalAliases);
        // Iris's core-profile normalMatrix is the same matrix as compatibility gl_NormalMatrix in each context.
        aliases.putIfAbsent("normalMatrix",aliases.get("lumen_gl_NormalMatrix"));
        String source=program.source().replaceAll("layout\\s*\\(std140\\)\\s*uniform\\s+LumenLegacyUniforms\\s*\\{[^}]*};","");
        var samplerDeclarations=SAMPLER_DECLARATION.matcher(source);
        var samplerHeader=new StringBuilder();var body=new StringBuilder(source.length());
        while(samplerDeclarations.find()){samplerHeader.append(samplerDeclarations.group()).append('\n');samplerDeclarations.appendReplacement(body,"");}
        samplerDeclarations.appendTail(body);source=body.toString();
        var header=new StringBuilder(fullscreen&&!vertex?"#define LUMEN_NATIVE 1\n":"").append(ABI).append(org.enyo.lumen.client.render.LegacyFrameInputs.GLSL).append("""
            layout(std140) uniform LumenEnvironment {
                vec4 biomeInfo;vec4 heldItems;vec4 potionInfo;vec4 eyeBrightness;vec4 centerDepth;vec4 lightningInfo;vec4 lightningPosition;vec4 dimensionInfo;vec4 visionEffects;vec4 playerInfo;
            } lumenLegacyEnvironment;
            """).append(expressions.declaration()).append(samplerHeader);
        // Large packs declare many shared uniforms. Scan the authored body once,
        // rather than traversing it separately for every uniform and draw layout.
        var referenced=new HashSet<String>();var identifiers=IDENTIFIER.matcher(source);
        while(identifiers.find())referenced.add(identifiers.group());
        for(String name:new TreeSet<>(program.uniforms().keySet())){
            if(!referenced.contains(name))continue;
            if(expressions.types().containsKey(name)){
                if(!expressions.types().get(name).equals(program.uniforms().get(name)))throw new IOException("Custom uniform type mismatch: "+name);
                String local="lumen_originalCustom_"+name;
                source=source.replaceAll("\\b"+Pattern.quote(name)+"\\b",local);
                header.append(program.uniforms().get(name)).append(' ').append(local).append("=(lumenCustom_").append(name).append(");\n");continue;
            }
            if(!aliases.containsKey(name)){
                String defaultValue=program.directives().get("uniformDefault."+name);
                if(defaultValue!=null){header.append(program.uniforms().get(name)).append(' ').append(name).append('=').append(defaultValue).append(";\n");continue;}
                String type=program.uniforms().get(name);
                if(!type.matches("bool|int|uint|float|double|[biud]?vec[234]|d?mat[234](?:x[234])?"))throw new IOException("Unsupported unbound uniform type: "+type+" "+name);
                // OpenGL initializes uniforms that Iris does not supply to zero.
                header.append(type).append(' ').append(name).append('=').append(type).append("(0);\n");continue;
            }
            // Keep authored uniforms as typed variables. Macro aliases rewrite function
            // parameters and local variables that intentionally shadow a matrix uniform.
            String type=program.uniforms().get(name);
            header.append(type).append(' ').append(name).append('=').append(type).append('(').append(aliases.get(name)).append(");\n");
        }
        if(vertex&&fullscreen){
            source=source.replaceAll("in\\s+(?:vec4|vec3)\\s+lumen_legacy(?:Vertex|Color|Normal|UV|Light)\\s*;","");
            source=source.replaceAll("(?:layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+vec3\\s+vaPosition\\s*;","")
                .replaceAll("(?:layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+vec2\\s+vaUV0\\s*;","");
            header.append("vec2 lumen_postUV=vec2(float(gl_VertexIndex==1||gl_VertexIndex==2),float(gl_VertexIndex>=2));\nvec4 lumen_legacyVertex=vec4(lumen_postUV,0,1);vec4 lumen_legacyUV=vec4(lumen_postUV,0,1);vec4 lumen_legacyColor=vec4(1);vec3 lumen_legacyNormal=vec3(0,0,1);vec4 lumen_legacyLight=vec4(0);\n");
            header.append("vec3 vaPosition=vec3(lumen_postUV,0);vec2 vaUV0=lumen_postUV;\n");
            for(var attribute:program.attributes().entrySet()){
                source=source.replaceAll("(?:layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+\\w+\\s+"+Pattern.quote(attribute.getKey())+"\\s*;","");
                header.append(attribute.getValue()).append(' ').append(attribute.getKey()).append('=').append(attribute.getValue().equals("vec4")?"vec4(0,0,0,1)":attribute.getValue()+"(0)").append(";\n");
            }
        }
        if(vertex&&!fullscreen){
            var modernInputs=Map.of("vaPosition","lumen_legacyVertex.xyz","vaColor","lumen_legacyColor","vaNormal","lumen_legacyNormal","vaUV0","lumen_legacyUV.xy","vaUV1","ivec2(0)","vaUV2","ivec2(lumen_legacyLight.xy)");
            var declarations=Pattern.compile("(?:layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+(\\w+)\\s+([^;{}]+);").matcher(source);var cleaned=new StringBuffer();
            while(declarations.find()){
                var remaining=Arrays.stream(declarations.group(2).split(",")).map(String::strip).filter(name->!modernInputs.containsKey(name)).toList();
                declarations.appendReplacement(cleaned,java.util.regex.Matcher.quoteReplacement(remaining.isEmpty()?"":"in "+declarations.group(1)+" "+String.join(",",remaining)+";"));
            }declarations.appendTail(cleaned);source=cleaned.toString();
            for(var input:new TreeMap<>(modernInputs).entrySet()){
                if(referenced.contains(input.getKey()))source=source.replaceAll("(?:layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+\\w+\\s+"+Pattern.quote(input.getKey())+"\\s*;","");
                header.append("#define ").append(input.getKey()).append(" (").append(input.getValue()).append(")\n");
            }
        }
        int newline=source.indexOf('\n');return source.substring(0,newline+1)+header+source.substring(newline+1);
    }
}
