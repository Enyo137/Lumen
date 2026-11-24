package org.enyo.lumen.client.render;

import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;

/** Pipeline shader helpers shared by Lumen's programs and the crowd renderer. */
public final class PipelineShaders {
    private PipelineShaders(){}
    public static Identifier vertex(RenderPipeline pipeline){return pipeline.getVertexShader();}
    public static Identifier fragment(RenderPipeline pipeline){return pipeline.getFragmentShader();}
    public static Identifier shader(RenderPipeline pipeline,ShaderType type){return type==ShaderType.VERTEX?vertex(pipeline):fragment(pipeline);}
    public static String vertexPath(RenderPipeline pipeline){var id=vertex(pipeline);return id==null?"":id.getPath();}
    public static ColorTargetState colorTarget(RenderPipeline pipeline){var targets=pipeline.getColorTargetStates();return targets.length==0?null:targets[0];}
    public static boolean binds(RenderPipeline pipeline,String uniform){
        return pipeline.getBindGroupLayouts().stream().anyMatch(layout->layout.getSamplers().contains(uniform)
            ||layout.getUniforms().stream().anyMatch(description->description.name().equals(uniform)));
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
        Identifier vertex=vertex(pipeline),id=shader(pipeline,type);
        if(vertex!=null&&PackProofPipelines.changedByPack(vertex,ShaderType.VERTEX)){
            String builtIn=PackProofPipelines.builtInShader(id,type);
            if(builtIn!=null)return builtIn;
        }
        return nativeSource(id,type);
    }
    /** The native shader text Lumen adapts, from Minecraft's currently loaded shader sources. */
    public static String nativeSource(Identifier id,ShaderType type){
        String source=LumenIncludes.nativeShader(id,type);
        if(source==null)throw new IllegalStateException("Native shader source unavailable: "+id+" ("+type+")");
        return source;
    }
}
