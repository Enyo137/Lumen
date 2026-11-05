package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.mixin.client.GpuDeviceAccessor;

final class ShaderProgram {
    static final String FULLSCREEN_VERTEX = """
            #version 450
            layout(location=0) out vec2 LumenUV;
            void main() {
                vec2 p=vec2(float((gl_VertexIndex<<1)&2),float(gl_VertexIndex&2));
                LumenUV=p; gl_Position=vec4(p*2.0-1.0,0.0,1.0);
            }
            """;
    static final String COPY_FRAGMENT = """
            #version 450
            layout(location=0) in vec2 LumenUV;
            layout(location=0) out vec4 fragColor;
            layout(set=0,binding=0) uniform sampler2D Source;
            void main() { fragColor=textureLod(Source,LumenUV,0.0); }
            """;
    /**
     * Exact box reduction of the previous level, as in Iris's area mip shader. A single bilinear
     * tap only averages correctly for even sizes; odd levels need partial-texel weights.
     */
    static final String MIP_FRAGMENT = """
            #version 450
            layout(location=0) out vec4 fragColor;
            layout(set=0,binding=0) uniform sampler2D Source;
            void main() {
                ivec2 inputSize=textureSize(Source,0),size=max(inputSize/2,ivec2(1)),tex=ivec2(gl_FragCoord.xy);
                // Integer overlap weights avoid cancellation at bright pixels far from the origin.
                ivec2 start=tex*(inputSize%size),base=tex*(inputSize/size)+start/size;
                start%=size;
                ivec2 end=start+inputSize,taps=(end+size-1)/size;
                vec4 sum=vec4(0.0);
                for(int y=0;y<taps.y;y++){
                    float weightY=float(min(end.y,(y+1)*size.y)-max(start.y,y*size.y));
                    for(int x=0;x<taps.x;x++)sum+=texelFetch(Source,min(base+ivec2(x,y),inputSize-1),0)*(float(min(end.x,(x+1)*size.x)-max(start.x,x*size.x))*weightY);
                }
                fragColor=sum/(float(inputSize.x)*float(inputSize.y));
            }
            """;
    /** Even reductions are one bilinear footprint; clamping also handles a one-texel axis. */
    static final String EVEN_MIP_FRAGMENT = """
            #version 450
            layout(location=0) out vec4 fragColor;
            layout(set=0,binding=0) uniform sampler2D Source;
            void main() {
                ivec2 size=max(textureSize(Source,0)/2,ivec2(1));
                fragColor=textureLod(Source,gl_FragCoord.xy/vec2(size),0.0);
            }
            """;
    final RenderPipeline pipeline;
    private final LumenPipelineBuilder.Sources sources;
    private final String debugFragment;

    ShaderProgram(String id, String vertexSource, String fragmentSource, List<String> samplers, List<GpuFormat> formats, boolean uniforms) {
        this(id,vertexSource,fragmentSource,samplers,formats,uniforms,null,true);
    }
    ShaderProgram(String id,String vertexSource,String fragmentSource,List<String> samplers,List<GpuFormat> formats,boolean uniforms,
            com.mojang.renderpearl.api.pipeline.DepthStencilState depth,boolean colorWrites) {
        this(id,vertexSource,fragmentSource,samplers,formats,uniforms,depth,colorWrites,null);
    }
    ShaderProgram(String id,String vertexSource,String fragmentSource,List<String> samplers,List<GpuFormat> formats,boolean uniforms,
            com.mojang.renderpearl.api.pipeline.DepthStencilState depth,boolean colorWrites,com.mojang.renderpearl.api.vertex.VertexFormat vertices) {
        Identifier vertex = Identifier.fromNamespaceAndPath("lumen", id + "/vertex");
        Identifier fragment = Identifier.fromNamespaceAndPath("lumen", id + "/fragment");
        debugFragment=fragmentSource;
        sources = new LumenPipelineBuilder.Sources(vertexSource, fragmentSource, List.of());
        var bindings = BindGroupLayout.builder();
        samplers.forEach(name -> bindings.withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER));
        if (uniforms) {
            for (String uniform : List.of("LumenFrame", "LumenPass", "LumenCamera", "LumenWorld", "LumenShadow", "LumenEnvironment")) bindings.withUniform(uniform, UniformType.UNIFORM_BUFFER);
            if(vertexSource.contains("uniform LumenCustom")||fragmentSource.contains("uniform LumenCustom"))bindings.withUniform("LumenCustom",UniformType.UNIFORM_BUFFER);
            if(vertexSource.contains("uniform LumenLegacyFrame")||fragmentSource.contains("uniform LumenLegacyFrame"))bindings.withUniform("LumenLegacyFrame",UniformType.UNIFORM_BUFFER);
        }
        var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("lumen", id))
                .withVertexShader(vertex).withFragmentShader(fragment)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false).withBindGroupLayout(bindings.build());
        if(depth!=null)builder.withDepthStencilState(depth);
        if(vertices!=null)builder.withVertexBinding(0,vertices);
        for (int index = 0; index < formats.size(); index++) builder.withColorTargetState(index, new ColorTargetState(Optional.empty(), formats.get(index),colorWrites?ColorTargetState.WRITE_ALL:0));
        pipeline = builder.build();
    }

    ShaderProgram(String generation, int index, NativeShaderPack.Pass pass, NativeShaderPack pack) {
        this(generation + "/pass_" + index, StorageShader.decorate(pass.vertexSource(),pack,null), StorageShader.decorate(pass.fragmentSource(),pack,null), List.copyOf(pass.inputs().keySet()),
                pass.outputs().stream().map(name -> GpuFormat.valueOf(pack.targets().get(name).format())).toList(), true);
        if(pack.legacy()!=null){
            if(LegacyGraphicsStages.present(pack.legacy(),pass.name()))
                LegacyGraphicsStages.register(pipeline,()->LegacyGraphicsStages.bridge(pack,pass.name(),java.util.Map.of(),true,false));
            else LegacyGraphicsStages.register(pipeline,List::of);
        }
    }

    /** Compiles the whole pipeline on the shader pool; {@link #compile} joins it. */
    void prewarm() { NativePipelines.prewarm(pipeline, () -> sources); }

    void compile() {
        if (NativePipelines.current(pipeline)) return;
        try { NativePipelines.compile(pipeline, () -> sources); }
        catch (RuntimeException failure) {
            if(Boolean.getBoolean("lumen.solasSmokeTest"))try{java.nio.file.Files.writeString(java.nio.file.Path.of("failed-legacy-pass.frag"),debugFragment);}catch(java.io.IOException ignored){}
            throw new IllegalStateException("Shader compilation failed: " + pipeline.getLocation() + "; inspect latest.log.", failure);
        }
    }

    void retire() {
        LegacyGraphicsStages.unregister(pipeline);
        NativePipelines.retire(pipeline);
    }
}
