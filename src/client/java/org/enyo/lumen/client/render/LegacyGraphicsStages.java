package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.io.IOException;
import java.util.*;
import java.util.function.Supplier;
import org.enyo.lumen.client.pack.*;

/** Extra original graphics stages, kept outside Minecraft's two-stage pipeline API. */
public final class LegacyGraphicsStages {
    public record Source(LegacyShaderCompiler.Stage stage,String source) { }
    private static final Map<RenderPipeline,Supplier<List<Source>>> SOURCES=new IdentityHashMap<>();
    private LegacyGraphicsStages() { }
    public static boolean present(LegacyPack pack,String name){return pack.programs().containsKey(name+".gsh")||pack.programs().containsKey(name+".tes");}
    public static boolean registered(RenderPipeline pipeline){return SOURCES.containsKey(pipeline);}
    public static List<Source> sources(RenderPipeline pipeline){return SOURCES.get(pipeline).get();}
    /** The registered supplier, to be evaluated on the compile pool. */
    public static Supplier<List<Source>> supplier(RenderPipeline pipeline){return SOURCES.get(pipeline);}
    public static void register(RenderPipeline pipeline,Supplier<List<Source>> sources){SOURCES.put(pipeline,sources);}
    public static void unregister(RenderPipeline pipeline){SOURCES.remove(pipeline);}
    /** Engine varyings carry per-draw overlay and boat coverage through authored stages. */
    public static String forward(String source,LegacyShaderCompiler.Stage stage,String type,String name,boolean flat){
        String input=name+"_input";String qualifier=flat?"flat ":"";
        String declarations=qualifier+"in "+type+" "+input+"[];\n"+qualifier+"out "+type+" "+name+(stage==LegacyShaderCompiler.Stage.TESS_CONTROL?"[]":"")+";\n";
        int newline=source.indexOf('\n');source=source.substring(0,newline+1)+declarations+source.substring(newline+1);
        if(stage==LegacyShaderCompiler.Stage.GEOMETRY){
            // Flat engine metadata is constant across a primitive.
            source=source.replace("EmitVertex();",name+"="+input+"[0];EmitVertex();");
        }else{
            String original="lumen_forward_"+name;
            source=source.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)","void "+original+"()");
            String value=stage==LegacyShaderCompiler.Stage.TESS_CONTROL?input+"[gl_InvocationID]":flat?input+"[0]":
                source.matches("(?s).*layout\\s*\\([^)]*\\bquads\\b[^)]*\\).*" )?"mix(mix("+input+"[0],"+input+"[1],gl_TessCoord.x),mix("+input+"[3],"+input+"[2],gl_TessCoord.x),gl_TessCoord.y)":
                "("+input+"[0]*gl_TessCoord.x+"+input+"[1]*gl_TessCoord.y+"+input+"[2]*gl_TessCoord.z)";
            source+="\nvoid main(){"+original+"();"+name+(stage==LegacyShaderCompiler.Stage.TESS_CONTROL?"[gl_InvocationID]":"")+"="+value+";}\n";
        }
        return source;
    }
    public static List<Source> bridge(NativeShaderPack pack,String name,Map<String,String> aliases,boolean fullscreen,boolean shadow){
        var result=new ArrayList<Source>();var expressions=new LegacyExpressions(pack.legacy().properties());
        for(var stage:List.of(LegacyShaderCompiler.Stage.TESS_CONTROL,LegacyShaderCompiler.Stage.TESS_EVALUATION,LegacyShaderCompiler.Stage.GEOMETRY)){
            var program=pack.legacy().programs().get(name+"."+stage.extension);if(program==null)continue;
            try{
                var stageAliases=new HashMap<>(aliases);
                if(!fullscreen){
                    String view=shadow?"lumenLegacyExtras.shadowView":"lumenLegacyCamera.viewRotation";
                    String projection=shadow?"lumenLegacyExtras.shadowProjection":"lumen_legacyProjection(lumenLegacyCamera.projection)";
                    stageAliases.put("lumen_gl_ModelViewMatrix",view);stageAliases.put("lumen_gl_ProjectionMatrix",projection);
                    stageAliases.put("lumen_gl_ModelViewProjectionMatrix","("+projection+"*"+view+")");
                    stageAliases.put("lumen_gl_NormalMatrix","transpose(inverse(mat3("+view+")))");
                }
                String source=LegacyPostPrograms.bridge(program,false,expressions,stageAliases,fullscreen);
                boolean last=stage==LegacyShaderCompiler.Stage.GEOMETRY||stage==LegacyShaderCompiler.Stage.TESS_EVALUATION&&!pack.legacy().programs().containsKey(name+".gsh");
                if(last){
                    var fragment=pack.legacy().programs().get(name+".fsh");
                    if(fragment!=null)source=LegacyGeometryAdapter.pruneVaryings(source,fragment.source(),stage==LegacyShaderCompiler.Stage.GEOMETRY);
                    String conversion="gl_Position.z=(gl_Position.w"+(shadow?"+":"-")+"gl_Position.z)*0.5;";
                    if(stage==LegacyShaderCompiler.Stage.GEOMETRY){
                        source=source.replaceAll("\\bEmitVertex\\s*\\(\\s*\\)","lumen_emitVertex()");
                        int newline=source.indexOf('\n');source=source.substring(0,newline+1)+"void lumen_emitVertex(){vec4 saved=gl_Position;"+conversion+"EmitVertex();gl_Position=saved;}\n"+source.substring(newline+1);
                    }else{
                        source=source.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)","void lumen_original_stage_main()");
                        source+="\nvoid main(){lumen_original_stage_main();"+conversion+"}\n";
                    }
                }
                result.add(new Source(stage,StorageShader.decorate(source,pack,null)));
            }catch(IOException exception){throw new IllegalArgumentException(name+"."+stage.extension+": "+exception.getMessage(),exception);}
        }
        return List.copyOf(result);
    }
}
