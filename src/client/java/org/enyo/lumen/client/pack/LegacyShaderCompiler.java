package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import org.lwjgl.util.shaderc.Shaderc;

/** Expands and translates original Iris GLSL without modifying the pack on disk. */
public final class LegacyShaderCompiler {
    public enum Stage {
        VERTEX("vsh",Shaderc.shaderc_vertex_shader), FRAGMENT("fsh",Shaderc.shaderc_fragment_shader),
        COMPUTE("csh",Shaderc.shaderc_compute_shader), GEOMETRY("gsh",Shaderc.shaderc_geometry_shader),
        TESS_CONTROL("tcs",Shaderc.shaderc_tess_control_shader), TESS_EVALUATION("tes",Shaderc.shaderc_tess_evaluation_shader);
        public final String extension;
        public final int shadercKind;
        Stage(String extension,int shadercKind){this.extension=extension;this.shadercKind=shadercKind;}
        public static Stage forFile(String path){return Arrays.stream(values()).filter(stage->path.endsWith("."+stage.extension)).findFirst().orElseThrow();}
        public boolean intermediate(){return this==GEOMETRY||this==TESS_CONTROL||this==TESS_EVALUATION;}
    }
    public record Program(String source,List<Integer> drawBuffers,Map<String,String> uniforms,Map<String,String> attributes,Map<String,String> varyings,Map<String,String> samplers,Map<String,String> directives) {
        public Program { drawBuffers=List.copyOf(drawBuffers); uniforms=Map.copyOf(uniforms); attributes=Map.copyOf(attributes); varyings=Map.copyOf(varyings); samplers=Map.copyOf(samplers);directives=Map.copyOf(directives); }
    }
    /** Fullscreen post programs, by path or bare name: composite*, deferred*, prepare*, begin*, final. */
    static final Pattern FULLSCREEN_PROGRAM=Pattern.compile("(?:.*/)?(?:(?:composite|deferred|prepare|begin)\\d*|final)(?:\\.fsh)?");
    private static final Pattern INCLUDE=Pattern.compile("^\\s*#include\\s+[\"<]([^\">]+)[\">]\\s*(?://.*)?$");
    private static final Pattern OPTION=Pattern.compile("^(\\s*)(?://\\s*)?#define\\s+(\\w+)(?:\\s+([^/\\s]+))?(.*)$");
    private static final Pattern UNIFORM=Pattern.compile("(?:layout\\s*+\\([^)]*+\\)\\s*+)?(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s++)*+\\buniform\\s++(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s++)*+(\\w+)\\s++([^;{}]++);");
    private static final Pattern VARYING=Pattern.compile("\\b(?:(?:flat|smooth|noperspective|centroid|sample)\\s+)*varying\\s+(\\w+)\\s+([^;{}]+)\\s*;");
    private static final Pattern ATTRIBUTE=Pattern.compile("\\battribute\\s+(\\w+)\\s+(\\w+)\\s*;");
    private LegacyShaderCompiler(){}
    private static final Pattern CONSTANT_OPTION=Pattern.compile("^(\\s*const\\s+(?:int|float)\\s+)(\\w+)(\\s*=\\s*)[^;]+;(.*)$");
    /** One immutable option selection; shared includes are expanded once per load. */
    static final class Expansion {
        private record Expanded(String text,int depth){}
        private final ShaderPackRepository.SourceReader reader;
        private final Map<String,String> options;
        private final Map<String,Expanded> cache=new HashMap<>();
        private final StringBuilder optionSource;
        private long cachedCharacters;
        Expansion(ShaderPackRepository.SourceReader reader,Map<String,String> options){this(reader,options,false);}
        Expansion(ShaderPackRepository.SourceReader reader,Map<String,String> options,boolean discoverOptions){
            this.reader=reader;this.options=Map.copyOf(options);optionSource=discoverOptions?new StringBuilder():null;
        }
        String optionSource(){return optionSource.toString();}
        String expand(String path)throws IOException{return expand(path,new ArrayDeque<>()).text();}
        private Expanded expand(String path,Deque<String> stack)throws IOException{
            ShaderPackRepository.validatePath(path);
            if(stack.contains(path))throw new IOException("Legacy shader include cycle: "+stack+" -> "+path);
            var cached=cache.get(path);
            if(stack.size()+(cached==null?1:cached.depth())>32)throw new IOException("Legacy shader includes exceed 32 levels.");
            if(cached!=null)return cached;
            stack.addLast(path);
            try{
                var result=new StringBuilder();int depth=1;
                for(String line:reader.text(path).split("\\R",-1)){
                    var include=INCLUDE.matcher(line);
                    if(include.matches()){
                        String target=include.group(1);
                        if(target.startsWith("/"))target=target.substring(1);
                        else{int slash=path.lastIndexOf('/');target=java.nio.file.Path.of((slash<0?"":path.substring(0,slash+1))+target).normalize().toString().replace('\\','/');}
                        var child=expand(target,stack);result.append(child.text());depth=Math.max(depth,child.depth()+1);
                    }else{
                        // Shared includes need one metadata scan, rather than
                        // a scan in every fully expanded program that uses them.
                        if(optionSource!=null)optionSource.append(line).append('\n');
                        if(!options.isEmpty()){
                            var option=OPTION.matcher(line);
                            if(option.matches()&&options.containsKey(option.group(2))&&(option.group(3)==null||option.group(4).contains("["))&&!(option.group(3)!=null&&line.stripLeading().startsWith("//"))){String value=options.get(option.group(2));line=option.group(3)==null?(value.equals("0")||value.equals("false")?"// #define ":"#define ")+option.group(2):"#define "+option.group(2)+" "+value;}
                            var constant=CONSTANT_OPTION.matcher(line);
                            if(constant.matches()&&options.containsKey(constant.group(2))&&constant.group(4).contains("["))line=constant.group(1)+constant.group(2)+constant.group(3)+options.get(constant.group(2))+";"+constant.group(4);
                        }
                        result.append(line).append('\n');
                    }
                    if(result.length()>4*1024*1024)throw new IOException("Expanded legacy shader exceeds 4 MiB: "+path);
                }
                var expanded=new Expanded(result.toString(),depth);
                // Bound temporary retention even for packs with many large programs.
                if(cachedCharacters+result.length()<=32*1024*1024){cache.put(path,expanded);cachedCharacters+=result.length();}
                return expanded;
            }finally{stack.removeLast();}
        }
    }
    private static List<String> declarations(String source){
        var result=new ArrayList<String>();int depth=0,start=0;
        for(int i=0;i<source.length();i++){char c=source.charAt(i);if(c=='('||c=='['||c=='{')depth++;else if(c==')'||c==']'||c=='}')depth--;else if(c==','&&depth==0){result.add(source.substring(start,i).strip());start=i+1;}}
        result.add(source.substring(start).strip());return result;
    }
    static String expand(ShaderPackRepository.SourceReader reader,String path,Map<String,String> options,Deque<String> stack)throws IOException {
        ShaderPackRepository.validatePath(path);
        if(stack.contains(path))throw new IOException("Legacy shader include cycle: "+stack+" -> "+path);
        if(stack.size()>=32)throw new IOException("Legacy shader includes exceed 32 levels.");
        stack.addLast(path);
        try {
            var result=new StringBuilder();
            for(String line:reader.text(path).split("\\R",-1)){
                var include=INCLUDE.matcher(line);
                if(include.matches()){
                    String target=include.group(1);
                    if(!target.startsWith("/")){
                        int slash=path.lastIndexOf('/');target=(slash<0?"":path.substring(0,slash+1))+target;
                        target=java.nio.file.Path.of(target).normalize().toString().replace('\\','/');
                    }else target=target.substring(1);
                    result.append(expand(reader,target,options,stack));
                }else{
                    var option=OPTION.matcher(line);
                    if(option.matches()&&options.containsKey(option.group(2))&&(option.group(3)==null||option.group(4).contains("["))&&!(option.group(3)!=null&&line.stripLeading().startsWith("//"))){
                        String value=options.get(option.group(2));
                        if(option.group(3)==null){line=value.equals("0")||value.equals("false")?"// #define "+option.group(2):"#define "+option.group(2);}
                        else line="#define "+option.group(2)+" "+value;
                    }
                    var constant=CONSTANT_OPTION.matcher(line);
                    if(constant.matches()&&options.containsKey(constant.group(2))&&constant.group(4).contains("["))line=constant.group(1)+constant.group(2)+constant.group(3)+options.get(constant.group(2))+";"+constant.group(4);
                    result.append(line).append('\n');
                }
                if(result.length()>4*1024*1024)throw new IOException("Expanded legacy shader exceeds 4 MiB: "+path);
            }
            return result.toString();
        }finally{stack.removeLast();}
    }
    static Program load(ShaderPackRepository.SourceReader reader,String path,Stage stage,Map<String,String> options)throws IOException{
        String expanded=expand(reader,path,options,new ArrayDeque<>());
        return translate(path,expanded,stage);
    }
    public static Program translate(String name,String expanded,Stage stage)throws IOException{
        var legacyBuffers=List.of("gcolor","gdepth","gnormal","composite","gaux1","gaux2","gaux3","gaux4");
        for(int index=0;index<legacyBuffers.size();index++)expanded=expanded.replaceAll("\\b"+legacyBuffers.get(index)+"(Format|ClearColor|Clear|MipmapEnabled)\\b","colortex"+index+"$1");
        String extraConfig="(?:colortex(?:[0-9]|[12][0-9]|3[01])ClearColor|shadowcolor[0-7](?:Format|Clear|ClearColor|MipmapEnabled)|noiseTextureResolution|shadowMapResolution|shadowDistance|shadowMapFov|shadowIntervalSize|sunPathRotation|shadowtex[01]Mipmap)";
        // Keep active DRAWBUFFERS comments through preprocessing; inactive branches disappear.
        expanded=expanded.replaceAll("/\\*\\s*DRAWBUFFERS\\s*:\\s*([0-9]+)\\s*\\*/","const int lumen_drawbuffers_$1=0;");
        var renderTargets=Pattern.compile("/\\*\\s*RENDERTARGETS\\s*:\\s*([0-9,\\s]+)\\*/").matcher(expanded);var marked=new StringBuffer();
        while(renderTargets.find())renderTargets.appendReplacement(marked,"const int lumen_rendertargets_"+renderTargets.group(1).strip().replaceAll("\\s+","").replace(',','_')+"=0;");renderTargets.appendTail(marked);expanded=marked.toString();
        // Iris reads buffer configuration inside block comments as well as code.
        var comments=Pattern.compile("/\\*[\\s\\S]*?\\*/").matcher(expanded);var kept=new StringBuffer();
        while(comments.find()){
            var constants=Pattern.compile("const\\s+(?:int|bool)\\s+(colortex(?:[0-9]|[12][0-9]|3[01])(?:Format|Clear|MipmapEnabled))\\s*=\\s*(\\w+)\\s*;").matcher(comments.group());
            var metadata=new StringBuilder(comments.group());
            while(constants.find())metadata.append("\nconst int lumen_config_").append(constants.group(1)).append('_').append(constants.group(2)).append("=0;\n");
            var extra=Pattern.compile("const\\s+(int|float|bool|vec4)\\s+("+extraConfig+")\\s*=\\s*([^;]+);").matcher(comments.group());
            while(extra.find())metadata.append("\nconst ").append(extra.group(1)).append(" lumen_metadata_").append(extra.group(2)).append('=').append(extra.group(3)).append(";\n");
            comments.appendReplacement(kept,java.util.regex.Matcher.quoteReplacement(metadata.toString()));
        }
        comments.appendTail(kept);expanded=kept.toString();
        expanded=expanded.replaceAll("(?m)^\\s*#version[^\\r\\n]*","");
        expanded="#version 450\n"+StandardMacros.header()+"#define MC_RENDER_QUALITY 1.0\n#define MC_SHADOW_QUALITY 1.0\n#define MC_HAND_DEPTH 0.125\n#define MC_NORMAL_MAP 1\n#define MC_SPECULAR_MAP 1\n"+renderStageDefines()+expanded;
        // Conditional preprocessing leaves thousands of empty lines in large
        // packs. They carry no tokens and needlessly inflate every later scan.
        String source=preprocess(name,expanded,stage).replaceAll("/\\*[\\s\\S]*?\\*/|//[^\\r\\n]*"," ").replaceAll("(?m)^[\\t ]*\\r?\\n","");
        var constantDeclarations=Pattern.compile("\\bconst\\s+\\w+\\s+(\\w+)\\s*=[^;{}]+;").matcher(source);
        var constantsSeen=new HashMap<String,String>();var constantsBody=new StringBuffer();int scopeDepth=0,scanned=0;
        while(constantDeclarations.find()){
            while(scanned<constantDeclarations.start()){char c=source.charAt(scanned++);if(c=='{')scopeDepth++;else if(c=='}')scopeDepth--;}
            String declaration=constantDeclarations.group(),normalized=declaration.replaceAll("\\s+","");
            boolean duplicate=scopeDepth==0&&normalized.equals(constantsSeen.putIfAbsent(constantDeclarations.group(1),normalized));
            constantDeclarations.appendReplacement(constantsBody,java.util.regex.Matcher.quoteReplacement(duplicate?"":declaration));
        }constantDeclarations.appendTail(constantsBody);source=constantsBody.toString();
        // These identifiers were legal in older compatibility GLSL versions.
        if(Pattern.compile("\\b(?:float|int|uint|bool|[iub]?vec[234])\\s+sample\\b").matcher(source).find())source=source.replaceAll("\\bsample\\b","lumen_legacySample");
        source=source.replaceAll("(?m)\\bprecision\\s+(?:lowp|mediump|highp)\\s+\\w+\\s*;","")
                .replaceAll("\\b(?:lowp|mediump|highp)\\s+","");
        source=source.replaceAll("\\buniform\\s+(layout\\s*\\([^)]*\\))\\s*","$1 uniform ");
        for(String function:List.of("fma","tanh","round","packSnorm4x8","unpackSnorm4x8","packUnorm4x8","unpackUnorm4x8","packSnorm2x16","unpackSnorm2x16","packUnorm2x16","unpackUnorm2x16"))if(Pattern.compile("\\b(?:float|uint|int|vec[234]|uvec[234]|ivec[234])\\s+"+function+"\\s*\\([^)]*\\)\\s*\\{").matcher(source).find())source=source.replaceAll("\\b"+function+"\\b","lumen_legacy_"+function);
        var directives=new TreeMap<String,String>();
        if(stage==Stage.VERTEX&&LegacyFullscreenCoverage.provesUnitQuad(source))directives.put("lumen.fullscreenUnitQuad","true");
        var extras=Pattern.compile("const\\s+(?:int|float|bool|vec4)\\s+(?:lumen_metadata_)?("+extraConfig+")\\s*=\\s*([^;]+);").matcher(source);
        while(extras.find())directives.put(extras.group(1),extras.group(2).strip());
        source=source.replaceAll("const\\s+(?:int|float|bool|vec4)\\s+lumen_metadata_"+extraConfig+"\\s*=\\s*[^;]+;","").replaceAll("const\\s+int\\s+shadowcolor[0-7]Format\\s*=\\s*\\w+\\s*;","");
        var marker=Pattern.compile("const\\s+int\\s+lumen_config_(colortex(?:[0-9]|[12][0-9]|3[01])(?:Format|Clear|MipmapEnabled))_(\\w+)\\s*=\\s*0\\s*;").matcher(source);
        while(marker.find())directives.put(marker.group(1),marker.group(2));source=marker.replaceAll("");
        var config=Pattern.compile("const\\s+(?:int|bool)\\s+(colortex(?:[0-9]|[12][0-9]|3[01])(?:Format|Clear|MipmapEnabled))\\s*=\\s*(\\w+)\\s*;").matcher(source);
        while(config.find())directives.put(config.group(1),config.group(2));
        source=source.replaceAll("const\\s+int\\s+colortex(?:[0-9]|[12][0-9]|3[01])Format\\s*=\\s*\\w+\\s*;","");
        var buffers=new ArrayList<Integer>();
        var draw=Pattern.compile("const\\s+int\\s+lumen_drawbuffers_([0-9]+)\\s*=\\s*0\\s*;").matcher(source);
        if(draw.find())for(char digit:draw.group(1).toCharArray())buffers.add(digit-'0');
        source=draw.replaceAll("");
        var targetMarker=Pattern.compile("const\\s+int\\s+lumen_rendertargets_([0-9_]+)\\s*=\\s*0\\s*;").matcher(source);
        if(targetMarker.find()){buffers.clear();for(String index:targetMarker.group(1).split("_"))buffers.add(Integer.parseInt(index));}source=targetMarker.replaceAll("");
        source=source.replaceAll("\\bsampler\\b","lumen_legacySampler");
        var uniforms=new TreeMap<String,String>();var samplers=new TreeMap<String,String>();var samplerDeclarations=new StringBuilder();
        if(Pattern.compile("\\buniform\\s+\\w*sampler\\w*\\s+[^;]*\\btexture\\b").matcher(source).find())source=source.replaceAll("\\btexture\\b(?!\\s*\\()","lumen_legacyTexture");
        for(String field:List.of("color","density","start","end","scale")){
            String symbol="lumen_legacyFog_"+field;
            var fog=Pattern.compile("\\bgl_Fog\\s*\\.\\s*"+field+"\\b").matcher(source);
            if(fog.find()){uniforms.put(symbol,field.equals("color")?"vec4":"float");source=fog.replaceAll(symbol);}
        }
        var usedNames=new HashSet<String>();var usage=Pattern.compile("\\b[A-Za-z_]\\w*\\b").matcher(UNIFORM.matcher(source).replaceAll(""));while(usage.find())usedNames.add(usage.group());
        var matcher=UNIFORM.matcher(source);var stripped=new StringBuffer();
        while(matcher.find()){
            String type=matcher.group(1);
            if(type.contains("sampler")||type.contains("image")){
                var active=new ArrayList<String>();for(String declaration:declarations(matcher.group(2)))if(usedNames.contains(declaration.strip())){samplers.put(declaration.strip(),type);active.add(declaration.strip());}
                String prefix=matcher.group().substring(0,matcher.start(2)-matcher.start());
                String replacement=active.stream().map(variable->prefix+variable+";").reduce("",String::concat);
                samplerDeclarations.append(replacement).append('\n');matcher.appendReplacement(stripped,"");
            }else{
                for(String declaration:declarations(matcher.group(2))){
                    String[] initialized=declaration.strip().split("=",2);String uniformName=initialized[0].strip();uniforms.put(uniformName,type);
                    if(initialized.length==2)directives.put("uniformDefault."+uniformName,initialized[1].strip());
                }
                matcher.appendReplacement(stripped,"");
            }
        }
        matcher.appendTail(stripped);source=stripped.toString();
        int declarationStart=source.indexOf('\n')+1;source=source.substring(0,declarationStart)+samplerDeclarations+source.substring(declarationStart);
        var attributes=new TreeMap<String,String>();matcher=ATTRIBUTE.matcher(source);
        while(matcher.find())attributes.put(matcher.group(2),matcher.group(1));
        source=matcher.replaceAll("in $1 $2;");
        if(stage==Stage.VERTEX){

            var extended=Pattern.compile("\\bin\\s+(\\w+)\\s+(mc_Entity|mc_midTexCoord|at_tangent|at_midBlock)\\s*;").matcher(source);
            while(extended.find())attributes.put(extended.group(2),extended.group(1));
        }
        if(stage.intermediate())source=source.replaceAll("\\bvarying\\s+(in|out)\\b","$1")
            .replaceAll("\\bgl_PositionIn\\s*\\[([^]]+)\\]","gl_in[$1].gl_Position");
        var varyings=new TreeMap<String,String>();matcher=VARYING.matcher(source);
        while(matcher.find())for(String variable:matcher.group(2).split(","))varyings.put(variable.strip(),matcher.group(1));
        matcher.reset();var varyingDeclarations=new StringBuilder();var varyingBody=new StringBuffer();
        while(matcher.find()){String qualifiers=matcher.group().substring(0,matcher.group().indexOf("varying"));varyingDeclarations.append(qualifiers).append(stage==Stage.VERTEX?"out ":"in ").append(matcher.group(1)).append(' ').append(matcher.group(2)).append(";\n");matcher.appendReplacement(varyingBody,"");}
        matcher.appendTail(varyingBody);source=varyingBody.toString();int varyingStart=source.indexOf('\n')+1;
        source=source.substring(0,varyingStart)+varyingDeclarations+source.substring(varyingStart);
        var modern=Pattern.compile("\\b"+(stage==Stage.VERTEX?"out":"in")+"\\s+(\\w+)\\s+([^;{}]+)\\s*;").matcher(source);
        if(stage!=Stage.COMPUTE)while(modern.find())for(String variable:modern.group(2).split(","))varyings.put(variable.strip().replaceFirst("\\s*\\[.*",""),modern.group(1));
        for(String nativeInput:List.of("Position","Color","Normal","UV0","UV1","UV2"))if(varyings.containsKey(nativeInput)){
            String renamed="lumen_legacyVarying"+nativeInput;
            source=source.replaceAll("\\b"+nativeInput+"\\b",renamed);varyings.put(renamed,varyings.remove(nativeInput));
        }
        source=source.replaceAll("\\bgl_VertexID\\b","gl_VertexIndex").replaceAll("\\btexture2DLod\\b|\\btexture3DLod\\b|\\btexture2DLodARB\\b","textureLod")
            .replaceAll("\\btexture2DGradARB\\b","textureGrad").replaceAll("\\btexture2D\\b|\\btexture3D\\b","texture");
        source=source.replaceAll("\\btexelFetch2D\\b|\\btexelFetch3D\\b","texelFetch").replaceAll("\\btexture2DProj\\b","textureProj");
        var header=new StringBuilder();
        for(String function:List.of("min3","max3","mid3"))if(Pattern.compile("\\b"+function+"\\s*\\(").matcher(source).find()){
            boolean declared=Pattern.compile("\\b\\w+\\s+"+function+"\\s*\\([^)]*\\)\\s*\\{").matcher(source).find();
            String renamed="lumen_legacy_"+function;source=source.replaceAll("\\b"+function+"\\b",renamed);
            if(!declared)for(String type:List.of("float","vec2","vec3","vec4","int","ivec2","ivec3","ivec4","uint","uvec2","uvec3","uvec4"))header.append(type).append(' ').append(renamed).append('(').append(type).append(" a,").append(type).append(" b,").append(type).append(" c){return ").append(function.equals("min3")?"min(a,min(b,c))":function.equals("max3")?"max(a,max(b,c))":"max(min(a,b),min(max(a,b),c))").append(";}\n");
        }
        if(stage==Stage.VERTEX&&Pattern.compile("\\blmtexcoord\\b").matcher(source).find()&&!Pattern.compile("\\bvec[234]\\s+lmtexcoord\\b").matcher(source).find())header.append("out vec2 lmtexcoord;\n");
        // Original voxel programs can fetch beyond a volume's shorter Y axis
        // or its old camera origin. Do not let undefined image reads seed lighting.
        var volumeVariables=new TreeSet<String>();
        var volumeDeclarations=Pattern.compile("\\b[iu]?sampler3D\\s+(\\w+)").matcher(source);
        while(volumeDeclarations.find())volumeVariables.add(volumeDeclarations.group(1));
        if(!volumeVariables.isEmpty()){
            var fetch=Pattern.compile("\\btexelFetch\\s*\\(\\s*("+String.join("|",volumeVariables)+")\\s*,").matcher(source);
            if(fetch.find()){
                source=fetch.replaceAll("lumen_legacyVolumeFetch($1,");
                for(String prefix:List.of("","i","u")){
                    String type=prefix+"vec4";
                    header.append(type).append(" lumen_legacyVolumeFetch(").append(prefix).append("sampler3D image,ivec3 p,int lod){if(lod<0||lod>=textureQueryLevels(image))return ").append(type).append("(0);ivec3 size=textureSize(image,lod);if(any(lessThan(p,ivec3(0)))||any(greaterThanEqual(p,size)))return ").append(type).append("(0);return texelFetch(image,p,lod);}\n");
                }
            }
        }
        if(source.contains("shadow2D")){
            source=source.replaceAll("\\bshadow2DLod\\b","lumen_shadow2DLod").replaceAll("\\bshadow2D\\b","lumen_shadow2D");
            header.append("vec4 lumen_shadow2D(sampler2DShadow s,vec3 p){return vec4(texture(s,p));}\nvec4 lumen_shadow2D(sampler2DShadow s,vec3 p,float b){return vec4(texture(s,p,b));}\nvec4 lumen_shadow2DLod(sampler2DShadow s,vec3 p,float l){return vec4(textureLod(s,p,l));}\n");
        }
        if(stage==Stage.VERTEX&&source.contains("gl_FrontColor")){source=source.replaceAll("\\bgl_FrontColor\\b","lumen_legacyFrontColor");header.append("out vec4 lumen_legacyFrontColor;\n");varyings.put("lumen_legacyFrontColor","vec4");}
        if(source.contains("gl_FogFragCoord")){
            source=source.replace("gl_FogFragCoord","lumen_legacyFogFragCoord");varyings.put("lumen_legacyFogFragCoord","float");
            header.append(stage==Stage.VERTEX?"out":"in").append(" float lumen_legacyFogFragCoord;\n");
        }
        if(stage==Stage.FRAGMENT){
            directives.put("legacyAlphaTest",Boolean.toString(Pattern.compile("\\bgl_Frag(?:Color|Data)\\b").matcher(source).find()));
            // Some compatibility-profile programs retain gl_Color alongside
            // their explicit vertex-color varying. Preserve that authored
            // interpolation instead of inventing a constant fragment color.
            if("vec4".equals(varyings.get("glColor")))source=source.replaceAll("\\bgl_Color\\b","glColor");
            // Modern Iris packs declare named outputs instead of gl_FragData.
            // Normalize them to the same logical output ABI before assigning native attachments.
            var named=Pattern.compile("(?:layout\\s*\\(\\s*location\\s*=\\s*(\\d+)\\s*\\)\\s*)?\\bout\\s+(float|[iu]?vec[234])\\s+(\\w+)\\s*;").matcher(source);
            var renamed=new LinkedHashMap<String,Integer>();var typed=new LinkedHashMap<String,String>();var typedLocations=new LinkedHashMap<String,Integer>();var withoutOutputs=new StringBuffer();int implicit=0;
            while(named.find()){
                if(named.group(3).startsWith("gl_")){named.appendReplacement(withoutOutputs,java.util.regex.Matcher.quoteReplacement(named.group()));continue;}
                int index=named.group(1)==null?implicit:Integer.parseInt(named.group(1));implicit=Math.max(implicit,index+1);
                if(named.group(2).endsWith("vec4")){renamed.put(named.group(3),index);directives.put("outputType."+index,named.group(2));named.appendReplacement(withoutOutputs,"");}
                else{typed.put(named.group(3),named.group(2));typedLocations.put(named.group(3),index);if(named.group(2).startsWith("i")||named.group(2).startsWith("u"))directives.put("outputType."+index,named.group(2).substring(0,1)+"vec4");named.appendReplacement(withoutOutputs,named.group(2)+" "+named.group(3)+";");}
            }
            named.appendTail(withoutOutputs);source=withoutOutputs.toString();
            for(var output:renamed.entrySet())source=source.replaceAll("\\b"+Pattern.quote(output.getKey())+"\\b","gl_FragData["+output.getValue()+"]");
            var outputs=Pattern.compile("gl_FragData\\s*\\[\\s*(\\d+)\\s*\\]").matcher(source);var indices=new TreeSet<Integer>();
            while(outputs.find())indices.add(Integer.parseInt(outputs.group(1)));
            indices.addAll(typedLocations.values());
            if(source.contains("gl_FragColor"))indices.add(0);
            boolean impliedBuffers=buffers.isEmpty();
            if(impliedBuffers)for(int index:indices)buffers.add(index);
            // Native fragment locations must be consecutive from zero and line up with the pass's
            // target list. Fullscreen programs therefore place each written index at its target's
            // position: without DRAWBUFFERS the targets are the written indices themselves (so
            // gl_FragData[2] after [0] is location 1); with DRAWBUFFERS/RENDERTARGETS, targets the
            // program never writes are dropped (Bliss's nether/end composite writes only indices 1
            // and 2), which leaves them untouched as Iris does. Output names keep their logical
            // index; only native locations and the target list change.
            var locationOf=new HashMap<Integer,Integer>();for(int index:indices)locationOf.put(index,index);
            if(stage==Stage.FRAGMENT&&FULLSCREEN_PROGRAM.matcher(name).matches()&&!indices.isEmpty()){
                if(impliedBuffers){int location=0;for(int index:indices)locationOf.put(index,location++);}
                else{
                    // OpenGL routes indices past the DRAWBUFFERS list to GL_NONE: those stay private
                    // variables (location -1) so the program still compiles, and the rest stay consecutive.
                    for(int index:indices)if(index>=buffers.size())locationOf.put(index,-1);
                    var routed=indices.headSet(buffers.size());
                    if(!routed.isEmpty()&&routed.size()!=buffers.size()){
                        var written=new ArrayList<Integer>();int location=0;
                        for(int index:routed){written.add(buffers.get(index));locationOf.put(index,location++);}
                        buffers.clear();buffers.addAll(written);
                    }
                }
            }
            for(int index:indices){
                if(locationOf.get(index)>=0)header.append("layout(location=").append(locationOf.get(index)).append(") out ");
                header.append(directives.getOrDefault("outputType."+index,"vec4")).append(" lumen_legacyOutput").append(index).append(";\n");
            }
            source=outputs.replaceAll("lumen_legacyOutput$1").replace("gl_FragColor","lumen_legacyOutput0");
            // Partial RGB writes, especially final, must still produce opaque alpha.
            boolean initializesOutputs=Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)\\s*\\{").matcher(source).find();
            source=source.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)\\s*\\{","void main(){"+indices.stream().map(i->"lumen_legacyOutput"+i+"="+directives.getOrDefault("outputType."+i,"vec4")+"(0,0,0,1);").reduce("",String::concat));
            // Translation owns these initializers; consumers need not reverse-engineer
            // their spelling. Typed wrapper outputs can overwrite them with undefined data.
            if(initializesOutputs&&!Pattern.compile("\\b(?:discard|demote|gl_SampleMask)\\b").matcher(source).find())
                for(int index:indices)if(!typedLocations.containsValue(index)&&locationOf.get(index)>=0)directives.put("lumen.initializedOutput."+locationOf.get(index),"true");
            if(!typed.isEmpty()){
                source=source.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)","void lumen_typedOutputMain()");
                var finish=new StringBuilder("\nvoid main(){lumen_typedOutputMain();");
                typed.forEach((outputName,type)->finish.append("lumen_legacyOutput").append(typedLocations.get(outputName)).append('=').append(directives.getOrDefault("outputType."+typedLocations.get(outputName),"vec4")).append('(').append(outputName).append(type.equals("float")?",0,0,1);":type.endsWith("vec2")?",0,1);":",1);"));
                source+=finish.append("}\n");
            }
        }
            for(String builtin:List.of("gl_ModelViewMatrix","gl_ModelViewProjectionMatrix","gl_ProjectionMatrix","gl_NormalMatrix")){
                if(source.contains(builtin))uniforms.put("lumen_"+builtin,builtin.equals("gl_NormalMatrix")?"mat3":"mat4");
                source=source.replace(builtin,"lumen_"+builtin);
            }
        if(stage==Stage.VERTEX){
            // Iris injects the modern line-program ABI when packs reference it
            // without declarations (including the Complementary family).
            var modernInputs=Map.of("vaPosition","vec3","vaColor","vec4","vaNormal","vec3","vaUV0","vec2","vaUV1","ivec2","vaUV2","ivec2");
            for(var input:new TreeMap<>(modernInputs).entrySet())if(Pattern.compile("\\b"+input.getKey()+"\\b").matcher(source).find()&&!Pattern.compile("\\b"+input.getValue()+"\\s+(?:\\w+\\s*,\\s*)*"+input.getKey()+"\\b").matcher(source).find())header.append("in ").append(input.getValue()).append(' ').append(input.getKey()).append(";\n");
            for(String matrix:List.of("modelViewMatrix","projectionMatrix"))if(!uniforms.containsKey(matrix)&&Pattern.compile("\\b"+matrix+"\\b").matcher(source).find()&&!Pattern.compile("\\bmat4\\s+"+matrix+"\\s*[;=]").matcher(source).find())uniforms.put(matrix,"mat4");
            header.append("in vec4 lumen_legacyVertex; in vec4 lumen_legacyColor; in vec3 lumen_legacyNormal; in vec4 lumen_legacyUV; in vec4 lumen_legacyLight;\n");

            if(source.contains("gl_TextureMatrix"))header.append("const mat4 lumen_textureMatrix[2]=mat4[2](mat4(1),mat4(vec4(1.0/256,0,0,0),vec4(0,1.0/256,0,0),vec4(0,0,1,0),vec4(0,0,0,1)));\n");
            source=source.replace("gl_TextureMatrix","lumen_textureMatrix").replace("gl_MultiTexCoord0","lumen_legacyUV").replace("gl_MultiTexCoord1","lumen_legacyLight")
                .replaceAll("\\bgl_Vertex\\b","lumen_legacyVertex").replaceAll("\\bgl_Color\\b","lumen_legacyColor").replaceAll("\\bgl_Normal\\b","lumen_legacyNormal");
            if(source.contains("ftransform")){
                uniforms.put("lumen_gl_ModelViewProjectionMatrix","mat4");
                header.append("vec4 lumen_ftransform(){return lumen_gl_ModelViewProjectionMatrix*lumen_legacyVertex;}\n");
                source=source.replaceAll("\\bftransform\\s*\\(\\s*\\)","lumen_ftransform()");
            }
        }
        if(stage.intermediate()){

            source=source.replaceAll("\\bgl_VerticesIn\\b","gl_in.length()");
        }
        StringBuilder block=new StringBuilder();
        if(!uniforms.isEmpty()){
            block.append("layout(std140) uniform LumenLegacyUniforms {\n");
            uniforms.forEach((key,type)->block.append(type).append(' ').append(key).append(";\n"));block.append("};\n");
        }
        int versionEnd=source.indexOf('\n');
        String extensions="";
        if(Pattern.compile("\\b(?:allInvocations(?:Equal)?|anyInvocation)(?:ARB)?\\s*\\(").matcher(source).find()){
            source=source.replaceAll("\\ballInvocationsEqual(?:ARB)?\\b","subgroupAllEqual").replaceAll("\\ballInvocations(?:ARB)?\\b","subgroupAll").replaceAll("\\banyInvocation(?:ARB)?\\b","subgroupAny");
        }
        if(source.contains("subgroup")||source.contains("gl_Subgroup")){
            extensions="#extension GL_KHR_shader_subgroup_basic : require\n";
            for(String feature:List.of("vote","arithmetic","ballot","shuffle","shuffle_relative","quad","clustered"))extensions+="#extension GL_KHR_shader_subgroup_"+feature+" : require\n";
        }
        source=source.substring(0,versionEnd+1)+extensions+block+header+source.substring(versionEnd+1);
        return new Program(source,buffers,uniforms,attributes,varyings,samplers,directives);
    }
    static String renderStageDefines(){
        String[] names={"NONE","SKY","SUNSET","CUSTOM_SKY","SUN","MOON","STARS","VOID","TERRAIN_SOLID","TERRAIN_CUTOUT_MIPPED","TERRAIN_CUTOUT","ENTITIES","BLOCK_ENTITIES","DESTROY","OUTLINE","DEBUG","HAND_SOLID","TERRAIN_TRANSLUCENT","TRIPWIRE","PARTICLES","CLOUDS","RAIN_SNOW","WORLD_BORDER","HAND_TRANSLUCENT"};
        var result=new StringBuilder();for(int i=0;i<names.length;i++)result.append("#define MC_RENDER_STAGE_").append(names[i]).append(' ').append(i).append('\n');return result.toString();
    }
    static String preprocess(String name,String source,Stage stage)throws IOException{
        return LegacyPreprocessor.process(name,source);
    }
}
