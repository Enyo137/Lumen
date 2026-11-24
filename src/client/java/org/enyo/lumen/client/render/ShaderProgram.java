package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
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
    private final ShaderSource sources;
    private static final java.util.concurrent.atomic.AtomicLong INSTANCES = new java.util.concurrent.atomic.AtomicLong();
    private final List<Identifier> shaderIds;
    private final String debugFragment;
    private Object compiledDevice;
    private long compiledGeneration=Long.MIN_VALUE;

    ShaderProgram(String id, String vertexSource, String fragmentSource, List<String> samplers, List<GpuFormat> formats, boolean uniforms) {
        this(id,vertexSource,fragmentSource,samplers,formats,uniforms,null,true);
    }
    ShaderProgram(String id,String vertexSource,String fragmentSource,List<String> samplers,List<GpuFormat> formats,boolean uniforms,
            com.mojang.blaze3d.pipeline.DepthStencilState depth,boolean colorWrites) {
        this(id,vertexSource,fragmentSource,samplers,formats,uniforms,depth,colorWrites,null);
    }
    ShaderProgram(String id,String vertexSource,String fragmentSource,List<String> samplers,List<GpuFormat> formats,boolean uniforms,
            com.mojang.blaze3d.pipeline.DepthStencilState depth,boolean colorWrites,com.mojang.blaze3d.vertex.VertexFormat vertices) {
        String unique = id + "_i" + INSTANCES.incrementAndGet();
        Identifier vertex = Identifier.fromNamespaceAndPath("lumen", unique + "/vertex");
        Identifier fragment = Identifier.fromNamespaceAndPath("lumen", unique + "/fragment");
        shaderIds = List.of(vertex, fragment);
        debugFragment=fragmentSource;
        sources = (shader, type) -> {
            if (shader.equals(vertex) && type == ShaderType.VERTEX) return vertexSource;
            if (shader.equals(fragment) && type == ShaderType.FRAGMENT) return fragmentSource;
            return null;
        };
        var bindings = BindGroupLayout.builder();
        samplers.forEach(bindings::withSampler);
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

    private boolean prewarmed;
    /** Compile both stages on the worker pool, using the exact source Minecraft's device will request. */
    void prewarm() {
        if (prewarmed) return;
        prewarmed = true;
        var cache=ShaderBinaryCache.runtime();var defines=pipeline.getShaderDefines();
        cache.prewarm(shaderIds.get(0).toDebugFileName(), com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(sources.get(shaderIds.get(0), ShaderType.VERTEX), defines), ShaderType.VERTEX);
        cache.prewarm(shaderIds.get(1).toDebugFileName(), com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(sources.get(shaderIds.get(1), ShaderType.FRAGMENT), defines), ShaderType.FRAGMENT);
    }

    void compile() {
        var device=RenderSystem.getDevice();
        var backend=((GpuDeviceAccessor)device).lumen$getBackend();
        long generation=backend instanceof NativePipelineCache cache?cache.lumen$generation():Long.MIN_VALUE;
        if(compiledDevice==device&&compiledGeneration==generation&&generation!=Long.MIN_VALUE)return;
        if (!RenderSystem.getDevice().precompilePipeline(pipeline, sources).isValid()) {
            if(Boolean.getBoolean("lumen.solasSmokeTest"))try{java.nio.file.Files.writeString(java.nio.file.Path.of("failed-legacy-pass.frag"),debugFragment);}catch(java.io.IOException ignored){}
            throw new IllegalStateException("Shader compilation failed: " + pipeline.getLocation() + "; inspect latest.log.");
        }
        compiledDevice=device;compiledGeneration=generation;
    }

    void retire() {
        compiledDevice=null;compiledGeneration=Long.MIN_VALUE;
        var device = RenderSystem.tryGetDevice();
        if (device != null && ((GpuDeviceAccessor)device).lumen$getBackend() instanceof NativePipelineCache cache) cache.lumen$retire(pipeline, shaderIds);
    }
}
