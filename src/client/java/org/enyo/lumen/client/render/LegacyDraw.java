package org.enyo.lumen.client.render;

import com.mojang.blaze3d.pipeline.*;import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.io.IOException;
import java.util.*;
import java.util.regex.*;
import org.enyo.lumen.client.pack.*;

/** Live legacy draw ABI. Native pack factories delegate here only for original programs. */
final class LegacyDraw {
    final NativeShaderPack pack;
    final String name;
    final LegacyShaderCompiler.Program vertex,fragment;
    final boolean extendedStages;
    final boolean vegetationCullingCompatible;
    final List<Integer> attachments;
    final int materialId,renderStage;
    final boolean sodium,shadow;
    final LegacyExpressions expressions;
    final Map<String,String> aliases;
    final Map<String,String> samplerNames=new LinkedHashMap<>();
    private Set<String> conflictingDefines=Set.of();
    LegacyDraw(NativeShaderPack pack,String name,List<String> outputs,boolean sodium,boolean shadow,int materialId,int renderStage){
        this.pack=pack;this.name=Objects.requireNonNull(name,"No original program fallback");this.sodium=sodium;this.shadow=shadow;this.materialId=materialId;this.renderStage=renderStage;
        vertex=pack.legacy().programs().get(name+".vsh");fragment=pack.legacy().programs().get(name+".fsh");
        extendedStages=LegacyGraphicsStages.present(pack.legacy(),name);
        vegetationCullingCompatible=VegetationCulling.compatibleStages(pack.legacy().programs().keySet());
        attachments=shadow?java.util.stream.IntStream.range(0,pack.shadow().colors().size()).boxed().toList():outputs.stream().map(output->Integer.parseInt(output.substring(8))).toList();
        expressions=new LegacyExpressions(pack.legacy().properties());
        aliases=new HashMap<>(Map.of("renderStage",Integer.toString(renderStage),"entityId",Integer.toString(materialId),"blockEntityId",Integer.toString(materialId),"currentRenderedItemId",Integer.toString(materialId),
            "atlasSize","textureSize("+(sodium?"u_BlockTex":"Sampler0")+",0)","entityColor","lumen_legacyEntityOverlay","shadowModelView","lumenLegacyExtras.shadowView","shadowProjection","lumenLegacyExtras.shadowProjection"));
        if(materialId==LegacyDrawInputs.DYNAMIC)for(String uniform:List.of("entityId","blockEntityId","currentRenderedItemId"))aliases.put(uniform,LegacyDrawInputs.ID);
        aliases.put("modelViewMatrix","lumenLegacyCamera.viewRotation");aliases.put("projectionMatrix","lumen_legacyProjection(lumenLegacyCamera.projection)");
        String alpha=pack.legacy().properties().getOrDefault("alphaTest."+name,LegacyDrawPrograms.defaultAlphaTest(name));
        String[] alphaParts=alpha.strip().split("\\s+");
        if(alphaParts.length==1&&!Set.of("OFF","FALSE","ALWAYS","NEVER").contains(alphaParts[0].toUpperCase(Locale.ROOT)))throw new IllegalArgumentException("Invalid alpha test: "+alpha);
        aliases.put("alphaTestRef",alphaParts.length==1?"0.0":Float.toString(Float.parseFloat(alphaParts[1])));
        if(renderStage==8||renderStage==10||renderStage==17)aliases.put("entityColor","vec4(0)");
        samplerNames.put("gtexture",sodium?"u_BlockTex":"Sampler0");samplerNames.put("texture",sodium?"u_BlockTex":"Sampler0");samplerNames.put("tex",sodium?"u_BlockTex":"Sampler0");
        samplerNames.put("lumen_legacyTexture",sodium?"u_BlockTex":"Sampler0");
        samplerNames.put("lightmap",sodium?"u_LightTex":"Sampler2");samplerNames.put("normals","LumenNormalTexture");samplerNames.put("specular","LumenSpecularTexture");
        pack.legacy().stageInputs().getOrDefault(name,Map.of()).keySet().forEach(samplerNames::remove);
    }
    LegacyDraw nativeDefines(RenderPipeline original){
        aliases.put("blendFunc",org.enyo.lumen.client.render.PipelineShaders.colorTarget(original).blendFunction().map(b->"ivec4("+glBlendFactor(b.color().sourceFactor())+","+glBlendFactor(b.color().destFactor())+","+glBlendFactor(b.alpha().sourceFactor())+","+glBlendFactor(b.alpha().destFactor())+")").orElse("ivec4(0)"));
        var names=new TreeSet<>(original.getShaderDefines().flags());names.addAll(original.getShaderDefines().values().keySet());
        String authored=vertex.source()+fragment.source();
        for(var stage:LegacyShaderCompiler.Stage.values())if(stage.intermediate()){
            var program=pack.legacy().programs().get(name+"."+stage.extension);if(program!=null)authored+=program.source();
        }
        String authoredSources=authored;
        names.removeIf(key->!authoredSources.contains(key)||!Pattern.compile("\\b"+Pattern.quote(key)+"\\b").matcher(authoredSources).find());
        conflictingDefines=Set.copyOf(names);return this;
    }
    private static int glBlendFactor(BlendFactor factor){return switch(factor.name()){
        case "ZERO"->0;case "ONE"->1;case "SRC_COLOR"->768;case "ONE_MINUS_SRC_COLOR"->769;case "SRC_ALPHA"->770;case "ONE_MINUS_SRC_ALPHA"->771;
        case "DST_ALPHA"->772;case "ONE_MINUS_DST_ALPHA"->773;case "DST_COLOR"->774;case "ONE_MINUS_DST_COLOR"->775;case "SRC_ALPHA_SATURATE"->776;
        case "CONSTANT_COLOR"->32769;case "ONE_MINUS_CONSTANT_COLOR"->32770;case "CONSTANT_ALPHA"->32771;case "ONE_MINUS_CONSTANT_ALPHA"->32772;
        default->throw new IllegalArgumentException("Unsupported blend factor: "+factor);
    };}
    /** Native decoding keeps its defines; already-preprocessed pack code keeps its identifiers. */
    static String isolateNativeDefines(String source,Set<String> names,boolean vertexStage){
        if(names.isEmpty())return source;
        String directives=new TreeSet<>(names).stream().map(name->"#undef "+name+"\n").reduce("",String::concat);
        int boundary=vertexStage?source.indexOf("vec4 lumen_legacyVertex,lumen_legacyColor"):source.indexOf('\n')+1;
        if(boundary<0)throw new IllegalStateException("Missing original vertex boundary");
        return source.substring(0,boundary)+directives+source.substring(boundary);
    }
    private boolean entityOverlay(){return fragment.uniforms().containsKey("entityColor")&&aliases.get("entityColor").equals("lumen_legacyEntityOverlay");}
    private boolean boatMask(){return !shadow&&name.equals("gbuffers_water")&&pack.images().containsKey(BoatWaterMask.IMAGE)&&!(BoatWaterMask.debugDisableCutout&&net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment());}
    Set<String> inputs(){
        var result=new HashSet<>(fragment.varyings().keySet());
        // SPIR-V reflects interface blocks by block type, rather than by their instance name.
        var blocks=Pattern.compile("\\bin\\s+(\\w+)\\s*\\{").matcher(fragment.source());
        while(blocks.find())result.add(blocks.group(1));
        if(entityOverlay())result.add("lumen_legacyEntityOverlay");if(boatMask())result.add("lumen_waterMaskSurface");return result;
    }
    static VertexFormat format(RenderPipeline pipeline){var formats=pipeline.getVertexFormatBindings();return formats.isEmpty()||formats.getFirst()==null?VertexFormat.builder(0).build():formats.getFirst();}
    void bindings(BindGroupLayout.Builder builder,RenderPipeline original){
        var existing=new HashSet<String>();original.getBindGroupLayouts().forEach(layout->layout.uniforms().forEach(uniform->existing.add(uniform.name())));
        bindings(builder,existing);
    }
    /** {@code existing} samplers are already declared by the native pipeline's own layouts. */
    void bindings(BindGroupLayout.Builder builder,Set<String> existing){
        builder.withUniform("LumenLegacyFrame",UniformType.UNIFORM_BUFFER);
        if(materialId==LegacyDrawInputs.DYNAMIC)builder.withUniform("LumenDrawMaterial",UniformType.UNIFORM_BUFFER);
        if(!expressions.types().isEmpty())builder.withUniform("LumenCustom",UniformType.UNIFORM_BUFFER);
        var names=new HashSet<>(pack.legacy().stageInputs().getOrDefault(name,Map.of()).keySet());
        var samplers=new HashMap<>(vertex.samplers());samplers.putAll(fragment.samplers());
        for(var stage:LegacyShaderCompiler.Stage.values())if(stage.intermediate()){
            var program=pack.legacy().programs().get(name+"."+stage.extension);if(program!=null){samplers.putAll(program.samplers());if(program.uniforms().containsKey("atlasSize"))names.add(sodium?"u_BlockTex":"Sampler0");}
        }
        samplers.keySet().stream().filter(samplerNames::containsKey).map(samplerNames::get).filter(sampler->!sampler.startsWith("Lumen")).forEach(names::add);
        if(vertex.uniforms().containsKey("atlasSize")||fragment.uniforms().containsKey("atlasSize"))names.add(sodium?"u_BlockTex":"Sampler0");
        names.removeAll(existing);names.forEach(name->builder.withUniform(name,com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER));
    }
    private String renameSamplers(String source,boolean vertexStage){
        source=isolateSamplerLocals(source,samplerNames.keySet());
        var declarations=Pattern.compile("(uniform\\s+sampler2D\\s+)([^;{}]+);").matcher(source);var split=new StringBuffer();
        while(declarations.find()){var replacement=new StringBuilder();for(String name:declarations.group(2).split(","))replacement.append(declarations.group(1)).append(name.strip()).append(";\n");declarations.appendReplacement(split,Matcher.quoteReplacement(replacement.toString()));}
        declarations.appendTail(split);source=split.toString();
        for(var alias:samplerNames.entrySet()){
            String key=alias.getKey(),replacement=alias.getValue();
            if(vertexStage)source=source.replaceAll("\\buniform\\s+\\w+\\s+"+Pattern.quote(key)+"\\s*;","");
            source=renameSamplerIdentifier(source,key,replacement);
        }
        var unique=new HashSet<String>();var duplicates=Pattern.compile("uniform\\s+sampler2D\\s+(\\w+)\\s*;").matcher(source);var result=new StringBuffer();
        while(duplicates.find())duplicates.appendReplacement(result,Matcher.quoteReplacement(unique.add(duplicates.group(1))?duplicates.group():""));duplicates.appendTail(result);source=result.toString();
        return source;
    }
    /** Preserve a local color named like a global sampler, including its initializer's outer lookup. */
    static String isolateSamplerLocals(String source,Set<String> samplerNames){
        int serial=0;
        for(String sampler:new TreeSet<>(samplerNames)){
            var declaration=Pattern.compile("\\b(?:float|int|uint|bool|[iub]?vec[234]|mat[234])\\s+("+Pattern.quote(sampler)+")(?=\\s*[=;,])");
            for(int cursor=0;;){
                var matcher=declaration.matcher(source);if(!matcher.find(cursor))break;
                if(structMember(source,matcher.start())){cursor=matcher.end();continue;}
                int depth=0;for(int i=0;i<matcher.start();i++){if(source.charAt(i)=='{')depth++;else if(source.charAt(i)=='}')depth--;}
                if(depth==0){cursor=matcher.end();continue;}
                int end=matcher.end(),nesting=depth;
                for(;end<source.length();end++){char c=source.charAt(end);if(c=='{')nesting++;else if(c=='}'&&--nesting<depth)break;}
                int initialized=source.indexOf(';',matcher.end());
                if(initialized<0||initialized>=end){cursor=matcher.end();continue;}
                String local="lumen_originalLocal_"+sampler+"_"+serial++;
                String tail=source.substring(initialized+1,end).replaceAll("\\b"+Pattern.quote(sampler)+"\\b(?!\\s*\\()",Matcher.quoteReplacement(local));
                source=source.substring(0,matcher.start(1))+local+source.substring(matcher.end(1),initialized+1)+tail+source.substring(end);
                cursor=matcher.start(1)+local.length();
            }
        }
        return source;
    }
    private static boolean structMember(String source,int position){
        var structs=Pattern.compile("\\bstruct\\s+\\w+\\s*\\{[^{}]*\\}").matcher(source);
        while(structs.find())if(position>=structs.start()&&position<structs.end())return true;
        return false;
    }
    private static String renameSamplerIdentifier(String source,String name,String replacement){
        var matcher=Pattern.compile("\\b"+Pattern.quote(name)+"\\b(?!\\s*\\()").matcher(source);var result=new StringBuffer();
        while(matcher.find()){
            int previous=matcher.start()-1;while(previous>=0&&Character.isWhitespace(source.charAt(previous)))previous--;
            boolean member=previous>=0&&source.charAt(previous)=='.'||structMember(source,matcher.start());
            matcher.appendReplacement(result,Matcher.quoteReplacement(member?matcher.group():replacement));
        }
        matcher.appendTail(result);return result.toString();
    }
    String fragmentSource(){
        try{
            String source=LegacyGeometryAdapter.fragment(fragment,expressions,aliases,attachments,shadow);
            if(boatMask()){
                source=insert(source,"flat in float lumen_waterMaskSurface;\n"+BoatWaterMask.GLSL);
                int main=source.lastIndexOf("void main(){")+"void main(){".length();
                source=source.substring(0,main)+"if(lumen_waterMaskSurface>0.5&&lumen_waterInsideBoat(vec4(gl_FragCoord.xy/lumenLegacyFrame.resolution*2.0-1.0,gl_FragCoord.z,1.0)))discard;"+source.substring(main);
            }
            if(materialId==LegacyDrawInputs.DYNAMIC)source=insert(source,LegacyDrawInputs.GLSL);
            if(entityOverlay())source=insert(source,"in vec4 lumen_legacyEntityOverlay;\n");
            source=renameSamplers(source,false);
            // atlasSize may be present even in a program that doesn't declare gtexture.
            if((fragment.uniforms().containsKey("atlasSize"))&&!Pattern.compile("uniform\\s+sampler2D\\s+"+(sodium?"u_BlockTex":"Sampler0")+"\\s*;").matcher(source).find())source=insert(source,"uniform sampler2D "+(sodium?"u_BlockTex":"Sampler0")+";\n");
            String alpha=pack.legacy().properties().getOrDefault("alphaTest."+name,org.enyo.lumen.client.pack.LegacyDrawPrograms.defaultAlphaTest(name));
            if(Boolean.parseBoolean(fragment.directives().getOrDefault("legacyAlphaTest","true"))&&alpha!=null&&!alpha.strip().equalsIgnoreCase("off")&&!alpha.strip().equalsIgnoreCase("false")){
                String[] test=alpha.strip().split("\\s+");if(test.length==1&&(test[0].equals("ALWAYS")||test[0].equals("NEVER")))test=new String[]{test[0],"0"};if(test.length!=2)throw new IOException("Invalid alpha test: "+alpha);
                String operator=switch(test[0]){case "GREATER"->">";case "GEQUAL"->">=";case "LESS"->"<";case "LEQUAL"->"<=";case "EQUAL"->"==";case "NOTEQUAL"->"!=";case "ALWAYS"->null;case "NEVER"->"never";default->throw new IOException("Unsupported alpha test: "+alpha);};
                if(source.contains("vec4 lumen_legacyOutput0;")&&operator!=null){float threshold=Float.parseFloat(test[1]);if(!extendedStages)source=EarlyAlphaRejection.apply(source,operator,threshold);int main=source.lastIndexOf('}');source=source.substring(0,main)+(operator.equals("never")?"discard;":"if(!(lumen_legacyOutput0.a"+operator+threshold+"))discard;")+source.substring(main);}
            }
            return isolateNativeDefines(StorageShader.decorate(insert(source,"#define LUMEN_NATIVE 1\n"),pack,null),conflictingDefines,false);
        }catch(IOException e){throw new IllegalArgumentException(name+": "+e.getMessage(),e);}
    }
    String vertexSource(String nativeSource,VertexFormat format,boolean terrain,boolean block){
        try{
            var consumer=extendedStages?new LegacyShaderCompiler.Program("#define LUMEN_EXTENDED_STAGES\n"+fragment.source(),fragment.drawBuffers(),fragment.uniforms(),fragment.attributes(),fragment.varyings(),fragment.samplers(),fragment.directives()):fragment;
            String source=terrain?LegacyGeometryAdapter.terrainVertex(nativeSource,vertex,consumer,format,sodium,shadow,expressions,aliases,
                    vertex.attributes().containsKey("mc_Entity")||"vec4".equals(vertex.attributes().get("at_midBlock"))?LegacyMaterialVolume.GLSL:null):
                LegacyGeometryAdapter.geometryVertex(nativeSource,vertex,consumer,format,block,shadow,materialId,expressions,aliases);
            if(terrain&&sodium)source=VegetationCulling.legacyVertex(source,shadow,extendedStages||!vegetationCullingCompatible);
            if(extendedStages)source=source.replace("gl_Position.z="+(shadow?"(gl_Position.w+gl_Position.z)":"(gl_Position.w-gl_Position.z)")+"*0.5;","");
            if(boatMask()&&terrain){
                source=insert(source,"flat out float lumen_waterMaskSurface;\n");
                source=source.replace("bool lumen_fluid=lumen_originalFluidUV(q.midUV);","bool lumen_fluid=lumen_originalFluidUV(q.midUV);lumen_waterMaskSurface=lumen_originalWaterUV(q.midUV)?1.0:0.0;");
            }
            if(materialId==LegacyDrawInputs.DYNAMIC)source=insert(source,LegacyDrawInputs.GLSL);
            if(!terrain&&entityOverlay()){
                source=insert(source,"out vec4 lumen_legacyEntityOverlay;\n");int main=source.lastIndexOf('}');
                source=source.substring(0,main)+"lumen_legacyEntityOverlay=vec4(LumenGeometryOverlay.rgb,1.0-LumenGeometryOverlay.a);\n"+source.substring(main);
            }
            source=renameSamplers(source,true);
            // Native vertex programs do not necessarily declare their fragment albedo sampler.
            var needed=new TreeSet<String>();
            vertex.samplers().keySet().stream().filter(samplerNames::containsKey).map(samplerNames::get).forEach(needed::add);
            if(vertex.uniforms().containsKey("atlasSize"))needed.add(sodium?"u_BlockTex":"Sampler0");
            for(String sampler:needed)if(!Pattern.compile("uniform\\s+sampler2D\\s+"+Pattern.quote(sampler)+"\\s*;").matcher(source).find())source=insert(source,"uniform sampler2D "+sampler+";\n");
            if(!shadow&&(renderStage==16||renderStage==23))source=source.replace("gl_Position.z=(gl_Position.w-gl_Position.z)*0.5;","gl_Position.z=(gl_Position.w-gl_Position.z*0.125)*0.5;");
            return isolateNativeDefines(StorageShader.decorate(source,pack,null),conflictingDefines,true);
        }catch(IOException e){throw new IllegalArgumentException(name+": "+e.getMessage(),e);}
    }
    boolean meshNeeded(VertexFormat format,boolean terrain){if(!terrain&&format.getElements().stream().noneMatch(element->element.name().equals("Position")))return false;return terrain||vertex.attributes().keySet().stream().anyMatch(attribute->Set.of("at_tangent","mc_midTexCoord","at_midBlock").contains(attribute))||
        (format.getElements().stream().noneMatch(element->element.name().equals("Normal"))&&vertex.source().split("\\blumen_legacyNormal\\b",-1).length>2&&!format.getElements().isEmpty());}
    void registerStages(RenderPipeline pipeline){
        // Ordinary original shaders can also carry matrices, arrays and blocks.
        // The native scalar rebinder overlaps their locations with engine varyings.
        if(!extendedStages){LegacyGraphicsStages.register(pipeline,List::of);return;}
        LegacyGraphicsStages.register(pipeline,()->{
            var stageAliases=new HashMap<>(aliases);stageAliases.put("entityColor","vec4(0)");
            var result=new ArrayList<LegacyGraphicsStages.Source>();
            for(var stage:LegacyGraphicsStages.bridge(pack,name,stageAliases,false,shadow)){
                String source=renameSamplers(stage.source(),false);
                if(pack.legacy().programs().get(name+"."+stage.stage().extension).uniforms().containsKey("atlasSize")){
                    String sampler=sodium?"u_BlockTex":"Sampler0";
                    if(!Pattern.compile("uniform\\s+sampler2D\\s+"+sampler+"\\s*;").matcher(source).find())source=insert(source,"uniform sampler2D "+sampler+";\n");
                }
                if(entityOverlay())source=LegacyGraphicsStages.forward(source,stage.stage(),"vec4","lumen_legacyEntityOverlay",false);
                if(boatMask())source=LegacyGraphicsStages.forward(source,stage.stage(),"float","lumen_waterMaskSurface",true);
                if(materialId==LegacyDrawInputs.DYNAMIC)source=insert(source,LegacyDrawInputs.GLSL);
                result.add(new LegacyGraphicsStages.Source(stage.stage(),isolateNativeDefines(source,conflictingDefines,false)));
            }
            return List.copyOf(result);
        });
    }
    ColorTargetState target(int logical,GpuFormat format,Optional<BlendFunction> nativeBlend){
        boolean used=fragment.drawBuffers().contains(logical);String rule=pack.legacy().properties().getOrDefault("blend."+name+".colortex"+logical,pack.legacy().properties().get("blend."+name));
        Optional<BlendFunction> blend=format.name().endsWith("UINT")||format.name().endsWith("SINT")?Optional.empty():rule==null?nativeBlend:blend(rule);return new ColorTargetState(blend,format,used?ColorTargetState.WRITE_ALL:0);
    }
    static Optional<BlendFunction> blend(String text){
        if(text.equalsIgnoreCase("off"))return Optional.empty();String[] factors=text.strip().split("\\s+");
        if(factors.length!=2&&factors.length!=4)throw new IllegalArgumentException("Invalid original blend rule: "+text);
        var src=BlendFactor.valueOf(factors[0]);var dst=BlendFactor.valueOf(factors[1]);
        return Optional.of(factors.length==2?new BlendFunction(src,dst):new BlendFunction(src,dst,BlendFactor.valueOf(factors[2]),BlendFactor.valueOf(factors[3])));
    }
    private static String insert(String source,String header){int end=source.indexOf('\n');return source.substring(0,end+1)+header+source.substring(end+1);}
}
