package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;

/** Minecraft 26.3 replaced the vertex/fragment accessors with a stage map and lists. */
public final class PipelineShaders {
    private PipelineShaders(){}
    public static Identifier vertex(RenderPipeline pipeline){return pipeline.getShaders().get(ShaderType.VERTEX);}
    public static Identifier fragment(RenderPipeline pipeline){return pipeline.getShaders().get(ShaderType.FRAGMENT);}
    public static String vertexPath(RenderPipeline pipeline){var id=vertex(pipeline);return id==null?"":id.getPath();}
    public static ColorTargetState colorTarget(RenderPipeline pipeline){var targets=pipeline.getColorTargetStates();return targets.isEmpty()?null:targets.getFirst();}
    /** Minecraft 26.3 order-independent transparency pipelines; Lumen forces classic transparency, so they never draw. */
    public static boolean orderIndependent(RenderPipeline pipeline){return pipeline.getLocation().getPath().startsWith("pipeline/oit_");}
    public static boolean binds(RenderPipeline pipeline,String uniform){
        return pipeline.getBindGroupLayouts().stream().anyMatch(layout->layout.uniforms().stream().anyMatch(description->description.name().equals(uniform)));
    }
    /** Copies native defines exactly; integer values stay integers so pack {@code #if} comparisons work. */
    public static void copyDefines(ShaderDefines defines,RenderPipeline.Builder builder){
        defines.flags().forEach(builder::withShaderDefine);
        defines.values().forEach((name,value)->{
            try{builder.withShaderDefine(name,Integer.parseInt(value.strip()));}
            catch(NumberFormatException notInteger){builder.withShaderDefine(name,Float.parseFloat(value));}
        });
    }
    /**
     * The native shader text a shaderpack program adapts for this pipeline. A core-shader resource
     * pack's replacement vertex shader can bring outputs and includes of its own that Lumen can't
     * adapt, so when a pack replaced it, both stages come from Minecraft's built-in shaders. Iris
     * likewise ignores core-shader resource packs while a shaderpack is active.
     */
    public static String nativeSource(RenderPipeline pipeline,ShaderType type){
        Identifier vertex=vertex(pipeline),id=type==ShaderType.VERTEX?vertex:fragment(pipeline);
        if(vertex!=null&&PackProofPipelines.changedByPack(vertex,ShaderType.VERTEX)){
            String builtIn=PackProofPipelines.builtInShader(id,type);
            if(builtIn!=null)return builtIn;
        }
        return nativeSource(id,type);
    }
    /** The native vertex shader text Lumen adapts, from Minecraft's currently loaded shader sources. */
    public static String nativeSource(Identifier id,ShaderType type){
        String source=LumenIncludes.nativeShader(id,type);
        if(source==null)throw new IllegalStateException("Native shader source unavailable: "+id+" ("+type+")");
        return source;
    }
}
