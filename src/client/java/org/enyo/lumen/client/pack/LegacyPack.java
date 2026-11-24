package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.io.StringReader;
import java.util.*;
import java.util.regex.Pattern;

/** Original shaderpack metadata and programs, retained for the Vulkan compatibility backend. */
public record LegacyPack(Map<String,LegacyShaderCompiler.Program> programs,Map<String,String> properties,
        Map<String,List<String>> screens,Map<String,List<String>> choices,Map<String,String> labels,List<String> runtimeBlockers,
        Map<String,Map<String,NativeShaderPack.Input>> stageInputs) {
    public LegacyPack(Map<String,LegacyShaderCompiler.Program> programs,Map<String,String> properties,Map<String,List<String>> screens,
            Map<String,List<String>> choices,Map<String,String> labels,List<String> runtimeBlockers){this(programs,properties,screens,choices,labels,runtimeBlockers,Map.of());}
    public LegacyPack {
        programs=Map.copyOf(programs);properties=Map.copyOf(properties);screens=Map.copyOf(screens);
        choices=Map.copyOf(choices);labels=Map.copyOf(labels);runtimeBlockers=List.copyOf(runtimeBlockers);
        var inputs=new LinkedHashMap<String,Map<String,NativeShaderPack.Input>>();stageInputs.forEach((name,value)->inputs.put(name,Map.copyOf(value)));stageInputs=Map.copyOf(inputs);
    }
    private static final Pattern DEFINE=Pattern.compile("(?m)^\\h*(//\\h*)?#define\\h+(\\w+)(?:\\h+([^\\s/]+))?([^\\r\\n]*)");
    private static final Pattern CONSTANT=Pattern.compile("(?m)^\\h*const\\h+(int|float)\\h+(\\w+)\\h*=\\h*([^;]+);\\h*//\\h*\\[([^]]+)\\]");
    private static final Pattern OPTION_CHOICES=Pattern.compile("\\[([^]]+)\\]");
    static NativeShaderPack load(String fileName,ShaderPackRepository.SourceReader reader,Map<String,String> overrides)throws IOException {
        return load(fileName,reader,overrides,"minecraft:overworld");
    }
    static NativeShaderPack load(String fileName,ShaderPackRepository.SourceReader reader,Map<String,String> overrides,String dimension)throws IOException {
        return load(fileName,reader,overrides,dimension,null);
    }
    static NativeShaderPack load(String fileName,ShaderPackRepository.SourceReader reader,Map<String,String> overrides,String dimension,LegacyProgramCache cache)throws IOException {
        String dimensionFolder=switch(dimension){case "minecraft:the_nether"->"world-1/";case "minecraft:the_end"->"world1/";default->"world0/";};
        var dimensionProperties=properties(reader,"dimension.properties");
        boolean explicitDimensions=dimensionProperties.keySet().stream().anyMatch(key->key.startsWith("dimension."));
        if(explicitDimensions)dimensionFolder="";
        String wildcard=explicitDimensions?"":"world0/";
        boolean matchedDimension=false;
        for(var entry:dimensionProperties.entrySet())if(entry.getKey().startsWith("dimension.")){
            String folder=entry.getKey().substring(10);ShaderPackRepository.validatePath(folder);
            var dimensions=List.of(entry.getValue().strip().split("\\s+"));
            if(dimensions.contains(dimension)){dimensionFolder=folder+"/";matchedDimension=true;}
            if(dimensions.contains("*"))wildcard=folder+"/";
        }
        if(explicitDimensions&&!matchedDimension)dimensionFolder=wildcard;
        // Iris selects a complete program set for a dimension. Missing stages
        // in that set must not resurrect unrelated programs from the root.
        if(!hasPrograms(reader,dimensionFolder))dimensionFolder=hasPrograms(reader,wildcard)?wildcard:"";
        String programFolder=dimensionFolder;
        var selectedPaths=new LinkedHashMap<String,String>();
        var optionFolders=new LinkedHashSet<>(List.of("","world0/","world-1/","world1/",dimensionFolder));
        for(String key:dimensionProperties.keySet())if(key.startsWith("dimension."))optionFolders.add(key.substring(10)+"/");
        var properties=properties(reader,"shaders.properties");
        var screens=new LinkedHashMap<String,List<String>>();
        properties.forEach((key,value)->{if(key.equals("screen")||key.startsWith("screen.")&&!key.endsWith(".columns"))screens.put(key.equals("screen")?"":key.substring(7),List.of(value.strip().split("\\s+")));});
        var labels=properties(reader,"lang/en_US.lang");
        var options=new LinkedHashMap<String,NativeShaderPack.Option>();var choices=new LinkedHashMap<String,List<String>>();
        var programSources=new LinkedHashSet<String>();
        var discovery=new LegacyShaderCompiler.Expansion(reader,Map.of(),true);
        for(String program:programNames())for(String extension:Arrays.stream(LegacyShaderCompiler.Stage.values()).map(stage->stage.extension).toList()){
            String path=program+"."+extension;
            String selected=programFolder+path;
            if(reader.exists(selected)){selectedPaths.put(path,selected);programSources.add(path);discovery.expand(selected);}
        }
        if(programSources.isEmpty())throw new IOException("Missing lumen.json or shaders/*.vsh/*.fsh shaderpack programs.");
        // Shader options belong to the pack, including programs present only in
        // other dimensions. A dimension switch must retain the same option keys.
        for(String folder:optionFolders)for(String program:programNames())for(var stage:LegacyShaderCompiler.Stage.values()){
            String path=folder+program+"."+stage.extension;if(reader.exists(path))discovery.expand(path);
        }
        var menuNames=new HashSet<String>();screens.values().forEach(menuNames::addAll);
        properties.forEach((key,value)->{if(key.startsWith("profile."))for(String token:value.split("\\s+"))menuNames.add(token.replaceFirst("^!","").split("=",2)[0]);});
        for(String source:List.of(discovery.optionSource())){
            var define=DEFINE.matcher(source);
            while(define.find()){
                String key=define.group(2),value=define.group(3),tail=define.group(4);
                var values=OPTION_CHOICES.matcher(tail);
                if(value==null&&menuNames.contains(key)){
                    options.putIfAbsent(key,new NativeShaderPack.Option("bool",define.group(1)==null?"1":"0",0,1));choices.putIfAbsent(key,List.of("0","1"));
                }else if(value!=null&&define.group(1)==null&&values.find())addOption(options,choices,key,value,values.group(1));
            }
            var constant=CONSTANT.matcher(source);
            while(constant.find())addOption(options,choices,constant.group(2),constant.group(3).strip(),constant.group(4));
        }
        var values=new LinkedHashMap<String,String>();options.forEach((key,value)->values.put(key,value.defaultValue()));
        for(var override:overrides.entrySet()){
            var option=options.get(override.getKey());if(option==null)throw new IOException("Unknown shader option: "+override.getKey());
            String value;try{value=option.validate(override.getValue());}catch(IllegalArgumentException e){throw new IOException(override.getKey()+": "+e.getMessage(),e);}
            if(!choices.get(override.getKey()).contains(value))throw new IOException("Unsupported choice for "+override.getKey()+": "+value);
            values.put(override.getKey(),value);
        }
        var profiles=new LinkedHashMap<String,Map<String,String>>();
        for(String key:properties.keySet())if(key.startsWith("profile."))profile(key.substring(8),properties,options,profiles,new HashSet<>());
        var expansion=new LegacyShaderCompiler.Expansion(reader,values);
        String shaderMacros=expansion.expand(selectedPaths.values().iterator().next());
        properties=LegacyResources.properties(reader,values,dimension,"shaders.properties",shaderMacros);
        var activeProperties=new TreeMap<>(properties);
        for(var entry:properties.entrySet())if(entry.getKey().startsWith("program."+dimensionFolder))activeProperties.put("program."+entry.getKey().substring(("program."+dimensionFolder).length()),entry.getValue());
        properties=activeProperties;
        for(String type:List.of("block","entity","item"))for(var entry:LegacyResources.properties(reader,values,dimension,type+".properties",shaderMacros).entrySet())if(entry.getKey().startsWith(type+"."))activeProperties.put("legacy."+entry.getKey(),entry.getValue());
        var programs=new LinkedHashMap<String,LegacyShaderCompiler.Program>();
        // Iris feature flags join the DH macros: both are environment defines ahead of each program.
        String distantMacros=org.enyo.lumen.client.compat.DistantHorizonsCompat.macros()+IrisFeatures.macros(properties);
        var translations=new LinkedHashMap<String,java.util.concurrent.CompletableFuture<LegacyShaderCompiler.Program>>();
        int translationWindow=org.enyo.lumen.client.render.ShaderBinaryCache.workers();
        var timing=org.enyo.lumen.client.dev.RenderPerformanceProbe.ENABLED?new org.enyo.lumen.client.dev.TranslationTimings():null;
        try {
        for(String path:programSources){
            String name=path.substring(0,path.length()-4);
            if("false".equals(properties.get("program."+name+".enabled")))continue;
            var stage=LegacyShaderCompiler.Stage.forFile(path);
            // Part of the translated source, so cached programs follow the DH state.
            String expanded=distantMacros+expansion.expand(selectedPaths.get(path));
            String selected=selectedPaths.get(path);
            long submitted=timing==null?0:System.nanoTime();
            translations.put(path,java.util.concurrent.CompletableFuture.supplyAsync(()->{
                long began=timing==null?0:timing.begin(submitted);
                try{return cache==null?LegacyShaderCompiler.translate(selected,expanded,stage):cache.translate(selected,expanded,stage);}
                catch(IOException e){throw new java.util.concurrent.CompletionException(e);}
                finally{if(timing!=null)timing.end(began);}
            },org.enyo.lumen.client.render.ShaderBinaryCache.executor()));
            // Keep expanded sources and intermediate translations bounded, even for huge packs.
            if(translations.size()>=translationWindow)collectTranslations(translations,programs);
        }
        collectTranslations(translations,programs);
        if(timing!=null)timing.report(fileName,dimension);
        } finally { translations.values().forEach(future->future.cancel(false)); }
        var blockers=new ArrayList<String>();
        var missingFeatures=IrisFeatures.missingRequired(properties);
        if(!missingFeatures.isEmpty())blockers.add("required Iris features "+String.join(", ",missingFeatures));
        for(String name:programNames()){
            if(programs.containsKey(name+".tcs")!=programs.containsKey(name+".tes"))blockers.add(name+": tessellation requires both .tcs and .tes");
            if((programs.containsKey(name+".gsh")||programs.containsKey(name+".tcs")||programs.containsKey(name+".tes"))&&(!programs.containsKey(name+".vsh")||!programs.containsKey(name+".fsh")))blockers.add(name+": extra graphics stages require vertex and fragment programs");
        }
        var images=LegacyResources.images(properties,programs);
        if(programs.values().stream().anyMatch(program->program.attributes().containsKey("mc_Entity")||"vec4".equals(program.attributes().get("at_midBlock"))))org.enyo.lumen.client.render.LegacyMaterialVolume.resources(images);
        if(programs.containsKey("gbuffers_water.fsh"))org.enyo.lumen.client.render.BoatWaterMask.resources(images);
        try{new LegacyExpressions(properties);}catch(IllegalArgumentException e){blockers.add("custom uniform expressions: "+e.getMessage());}
        var legacy=new LegacyPack(programs,properties,screens,choices,labels,blockers);
        // Native passes are populated only when the complete selected program set can run.
        // Keeping metadata available lets the options screen inspect an unsupported pack safely.
        var targets=new LinkedHashMap<String,NativeShaderPack.Target>();
        var textures=new LinkedHashMap<String,NativeShaderPack.Texture>();
        var passes=new ArrayList<NativeShaderPack.Pass>();
        String presentation="legacyFinal";
        NativeShaderPack.Terrain terrain=null;NativeShaderPack.Shadow shadow=null;Map<String,NativeShaderPack.Geometry> geometry=Map.of();
        try{terrain=LegacyDrawPrograms.terrain(legacy);geometry=LegacyDrawPrograms.geometry(legacy);shadow=LegacyDrawPrograms.shadow(legacy);}
        catch(IOException|IllegalArgumentException e){blockers.add("original draw rules: "+e.getMessage());}
        if(blockers.isEmpty())LegacyPostPrograms.graph(legacy,reader,targets,textures,passes,values);
        else if(programs.containsKey("final.fsh")){
            // Plan real resource ownership even while unsupported draw adapters prevent activation.
            try{LegacyPostPrograms.graph(legacy,reader,targets,textures,passes,values);}
            catch(IOException e){blockers.add("resource/pass integration: "+e.getMessage());}
            passes.clear();
        }
        if(programs.keySet().stream().anyMatch(path->path.startsWith("gbuffers_")||path.equals("shadow.vsh"))){
            try{
                var inputs=LegacyProgramInputs.geometry(legacy,reader,targets,textures);
                legacy=new LegacyPack(programs,properties,screens,choices,labels,blockers,inputs);
            }catch(IOException e){blockers.add("geometry resources: "+e.getMessage());legacy=new LegacyPack(programs,properties,screens,choices,labels,blockers);}
        }else legacy=new LegacyPack(programs,properties,screens,choices,labels,blockers);
        if(targets.isEmpty())targets.put(presentation,new NativeShaderPack.Target("RGBA8_UNORM",1,0,0,false,false,false,List.of(0f,0f,0f,1f)));
        var materials=terrain==null&&geometry.isEmpty()?null:new NativeShaderPack.Materials(Map.of(),true,Map.of(),null,true,true,"labpbr");
        return new NativeShaderPack(fileName,fileName,1,targets,textures,passes,presentation,options,profiles,values,Set.of(),false,terrain,shadow,geometry,materials,images,null,legacy,LegacyResources.bufferDefinitions(properties,reader));
    }
    private static void collectTranslations(Map<String,java.util.concurrent.CompletableFuture<LegacyShaderCompiler.Program>> pending,Map<String,LegacyShaderCompiler.Program> programs)throws IOException{
        try{for(var entry:pending.entrySet())programs.put(entry.getKey(),entry.getValue().join());pending.clear();}
        catch(java.util.concurrent.CompletionException e){if(e.getCause() instanceof IOException io)throw io;if(e.getCause() instanceof RuntimeException runtime)throw runtime;throw e;}
    }
    private static void addOption(Map<String,NativeShaderPack.Option> options,Map<String,List<String>> choices,String key,String value,String list)throws IOException {
        try{
            var items=List.of(list.strip().split("\\s+"));double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
            for(String item:items){double number=Double.parseDouble(item);min=Math.min(min,number);max=Math.max(max,number);}
            if(!items.contains(value))return;
            var option=new NativeShaderPack.Option(items.stream().anyMatch(i->i.contains("."))?"float":"int",value,min,max);
            options.putIfAbsent(key,new NativeShaderPack.Option(option.type(),option.validate(value),min,max));
            choices.putIfAbsent(key,items.stream().map(option::validate).distinct().toList());
        }catch(NumberFormatException ignored){/* symbolic, non-option shader defines */}
    }
    private static Map<String,String> profile(String name,Map<String,String> properties,Map<String,NativeShaderPack.Option> options,Map<String,Map<String,String>> result,Set<String> stack)throws IOException{
        if(result.containsKey(name))return result.get(name);
        if(!stack.add(name))throw new IOException("Shader profile cycle: "+stack);
        String body=properties.get("profile."+name);if(body==null)throw new IOException("Missing shader profile: "+name);
        var values=new LinkedHashMap<String,String>();
        for(String token:body.strip().split("\\s+")){
            if(token.startsWith("profile."))values.putAll(profile(token.substring(8),properties,options,result,stack));
            else{
                String[] pair=token.replaceFirst("^!","").split("=",2);var option=options.get(pair[0]);if(option==null)continue;
                try{values.put(pair[0],option.validate(pair.length==2?pair[1]:token.startsWith("!")?"0":"1"));}catch(IllegalArgumentException e){org.slf4j.LoggerFactory.getLogger(LegacyPack.class).debug("Ignoring invalid shader profile option {}: {}",name,token);}
            }
        }
        stack.remove(name);result.put(name,Map.copyOf(values));return values;
    }
    static Map<String,String> properties(ShaderPackRepository.SourceReader reader,String path)throws IOException {
        if(!reader.exists(path))return Map.of();
        var p=new Properties();p.load(new StringReader(reader.text(path)));var result=new TreeMap<String,String>();
        p.forEach((key,value)->result.put(key.toString(),value.toString()));return result;
    }
    private static boolean hasPrograms(ShaderPackRepository.SourceReader reader,String folder)throws IOException{
        for(String program:programNames())for(var stage:LegacyShaderCompiler.Stage.values())
            if(reader.exists(folder+program+"."+stage.extension))return true;
        return false;
    }
    private static List<String> programNames(){
        var names=new ArrayList<>(List.of("final","shadow","gbuffers_basic","gbuffers_textured","gbuffers_textured_lit","gbuffers_terrain","gbuffers_water","gbuffers_entities","gbuffers_entities_translucent","gbuffers_block","gbuffers_block_translucent","gbuffers_hand","gbuffers_hand_water","gbuffers_armor_glint","gbuffers_spidereyes","gbuffers_beaconbeam","gbuffers_clouds","gbuffers_weather","gbuffers_damagedblock","gbuffers_skybasic","gbuffers_skytextured"));
        names.addAll(List.of("gbuffers_terrain_solid","gbuffers_terrain_cutout","gbuffers_particles","gbuffers_particles_translucent","gbuffers_item","gbuffers_line","gbuffers_lightning","gbuffers_entities_glowing","shadow_solid","shadow_cutout","shadow_water","shadow_entities","shadow_block","shadow_lightning",
            "dh_terrain","dh_water","dh_shadow","dh_generic"));
        for(String kind:List.of("setup","begin","prepare","deferred","composite","shadowcomp"))for(int i=0;i<100;i++){
            String name=kind+(i==0?"":i);names.add(name);for(char suffix='a';suffix<='z';suffix++)names.add(name+"_"+suffix);
        }
        return names;
    }
}
