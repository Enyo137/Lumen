package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.pack.LegacyDrawPrograms;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.mixin.client.GpuDeviceAccessor;

/**
 * Iris's Distant Horizons path on Vulkan: DH's own LOD buffers drawn by the pack's dh_terrain and dh_water
 * programs into the gbuffers, against a separate LOD depth buffer that packs read as dhDepthTex0/1.
 */
final class DistantHorizonsRenderer implements AutoCloseable {
    /** DH nudges LOD column edges by this many blocks to hide seams. */
    private static final float MICRO_OFFSET=0.01f;
    final Program terrain,water;
    private final NativeShaderPack pack;
    private GpuTexture depth;
    private GpuTextureView depthView;
    private GpuBuffer origins;
    private ByteBuffer originData;
    private int originStride,originCapacity;

    final class Program {
        final String name;
        final LegacyDraw legacy;
        final List<String> outputs;
        /** Below eight targets, attachment zero mirrors colortex0 into Minecraft's color like other gbuffer draws. */
        final boolean sceneOutput;
        final RenderPipeline pipeline;
        private final List<Identifier> shaderIds;
        private final NativeCompilation compilation=new NativeCompilation();
        Program(String generation,String name,boolean translucent)throws IOException{
            this.name=name;outputs=LegacyDrawPrograms.outputs(pack.legacy(),List.of(name));sceneOutput=outputs.size()<8;
            legacy=new LegacyDraw(pack,name,outputs,false,false,-1,translucent?17:8);
            // dh_water may reuse dh_terrain, so the pass, not the program, names the pipeline.
            String id=generation+"/distant_horizons/"+(translucent?"translucent":"opaque");
            Identifier vertex=Identifier.fromNamespaceAndPath("lumen",id+"/vertex"),fragment=Identifier.fromNamespaceAndPath("lumen",id+"/fragment");
            shaderIds=List.of(vertex,fragment);
            var builder=RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("lumen",id))
                .withVertexShader(vertex).withFragmentShader(fragment)
                // Iris draws DH water double-sided, like DH's own transparent pass.
                .withCull(!translucent).withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withDepthStencilState(Optional.of(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,true)))
                .withVertexBinding(0,LegacyGeometryAdapter.DISTANT_HORIZONS_FORMAT);
            var bindings=BindGroupLayout.builder();
            if(pack.materials()!=null)for(String sampler:List.of("LumenMaterialTexture","LumenNormalTexture","LumenSpecularTexture"))bindings.withSampler(sampler);
            if(pack.shadow()!=null)ShadowRenderer.samplers(pack.shadow()).forEach(bindings::withSampler);
            for(String uniform:List.of("LumenFrame","LumenPass","LumenCamera","LumenWorld","LumenShadow","LumenEnvironment","LumenDistantDraw"))bindings.withUniform(uniform,UniformType.UNIFORM_BUFFER);
            legacy.bindings(bindings,Set.of());
            builder.withBindGroupLayout(bindings.build());
            // Without a blend directive, DH's transparent pass blends like vanilla translucency.
            Optional<BlendFunction> blend=translucent?Optional.of(BlendFunction.TRANSLUCENT):Optional.empty();
            if(sceneOutput)builder.withColorTargetState(0,legacy.target(0,GpuFormat.RGBA8_UNORM,blend));
            for(int i=0;i<outputs.size();i++)builder.withColorTargetState(i+(sceneOutput?1:0),legacy.target(legacy.attachments.get(i),GpuFormat.valueOf(pack.targets().get(outputs.get(i)).format()),blend));
            pipeline=TranslucentShader.build(builder);
            legacy.registerStages(pipeline);
        }
        void compile(){
            if(compilation.valid())return;
            String vertexSource=vertexSource(pack,legacy),fragmentSource=fragmentSource(legacy);
            ShaderSource source=(id,type)->type==ShaderType.VERTEX?vertexSource:type==ShaderType.FRAGMENT?fragmentSource:null;
            if(!RenderSystem.getDevice().precompilePipeline(pipeline,source).isValid())throw new IllegalStateException(name+" shader compilation failed; inspect latest.log.");
            compilation.compiled();
        }
        void retire(){
            var device=RenderSystem.tryGetDevice();
            if(device!=null&&((GpuDeviceAccessor)device).lumen$getBackend() instanceof NativePipelineCache cache)cache.lumen$retire(pipeline,shaderIds);
        }
    }

    /** Null unless the pack ships dh_terrain; dh_water falls back to it, as in Iris. */
    static DistantHorizonsRenderer create(String generation,NativeShaderPack pack){
        if(pack.legacy()==null||!org.enyo.lumen.client.compat.DistantHorizonsCompat.loaded())return null;
        String terrain=LegacyDrawPrograms.select(pack.legacy(),"dh_terrain");if(terrain==null)return null;
        String water=LegacyDrawPrograms.select(pack.legacy(),"dh_water");
        for(String name:new String[]{terrain,water})if(name!=null&&LegacyGraphicsStages.present(pack.legacy(),name)){
            org.enyo.lumen.client.LumenClient.LOGGER.warn("Lumen: {} uses geometry or tessellation stages, which Distant Horizons LODs do not support yet",name);return null;
        }
        try{return new DistantHorizonsRenderer(generation,pack,terrain,water);}
        catch(IOException|IllegalArgumentException e){org.enyo.lumen.client.LumenClient.LOGGER.warn("Lumen: Distant Horizons programs unavailable for {}: {}",pack.name(),e.getMessage());return null;}
    }
    private DistantHorizonsRenderer(String generation,NativeShaderPack pack,String terrain,String water)throws IOException{
        this.pack=pack;this.terrain=new Program(generation,terrain,false);this.water=new Program(generation,water==null?terrain:water,true);
    }
    void compile(){terrain.compile();water.compile();}
    void register(ComputeGraph graph){graph.register(terrain.pipeline);graph.register(water.pipeline);}
    Program program(boolean translucent){return translucent?water:terrain;}
    GpuTextureView depthView(){return depthView;}
    /** LOD depth uses the gbuffer convention (reverse, cleared to zero); conversion yields Iris's dhDepthTex values. */
    void beginFrame(int width,int height){
        if(depth==null||depth.getWidth(0)!=width||depth.getHeight(0)!=height){
            closeDepth();var device=RenderSystem.getDevice();
            depth=device.createTexture("Lumen Distant Horizons depth",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_COPY_SRC,GpuFormat.D32_FLOAT,width,height,1,1);
            depthView=device.createTextureView(depth);
        }
        RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(depth,0.0);
    }
    /** Must run before the pass opens: every draw's origin is uploaded in one write. */
    void uploadOrigins(List<DistantHorizonsDraw> draws){
        if(draws.isEmpty())return;
        if(originStride==0){int alignment=Math.max(1,RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment());originStride=(16+alignment-1)/alignment*alignment;}
        int required=draws.size()*originStride;
        if(required>originCapacity){
            if(origins!=null)origins.close();
            originCapacity=Integer.highestOneBit(required-1)<<1;
            origins=RenderSystem.getDevice().createBuffer(()->"Lumen Distant Horizons origins",GpuBuffer.USAGE_UNIFORM|GpuBuffer.USAGE_COPY_DST,originCapacity);
            originData=ByteBuffer.allocateDirect(originCapacity).order(ByteOrder.nativeOrder());
        }
        var data=originData.clear();
        for(int i=0;i<draws.size();i++){var draw=draws.get(i);data.position(i*originStride);data.putFloat(draw.x()).putFloat(draw.y()).putFloat(draw.z()).putFloat(MICRO_OFFSET);}
        data.position(0).limit(required);
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(origins.slice(0,required),data);
    }
    void draw(RenderPass pass,List<DistantHorizonsDraw> draws){
        for(int i=0;i<draws.size();i++){
            var draw=draws.get(i);
            pass.setUniform("LumenDistantDraw",origins.slice((long)i*originStride,16));
            pass.setVertexBuffer(0,draw.vertices().slice());
            pass.setIndexBuffer(draw.indices(),com.mojang.blaze3d.IndexType.INT);
            pass.drawIndexed(draw.indexCount(),1,0,0,0);
        }
    }
    static String vertexSource(NativeShaderPack pack,LegacyDraw legacy){
        try{return StorageShader.decorate(LegacyGeometryAdapter.distantVertex(legacy.vertex,legacy.fragment,legacy.expressions,legacy.aliases),pack,null);}
        catch(IOException e){throw new IllegalArgumentException(legacy.name+": "+e.getMessage(),e);}
    }
    static String fragmentSource(LegacyDraw legacy){return withTextureHelpers(legacy.fragmentSource());}
    /** Iris injects these for DH programs; LOD block textures are not exposed, so LODs keep their vertex color. */
    private static String withTextureHelpers(String fragment){
        if(!fragment.contains("dh_hasTexture")&&!fragment.contains("dh_sampleTexture")&&!fragment.contains("dh_blockFaceUv"))return fragment;
        int line=fragment.indexOf('\n')+1;
        return fragment.substring(0,line)+"bool dh_hasTexture(){return false;}\nvec2 dh_blockFaceUv(){return vec2(0);}\nvec4 dh_sampleTexture(){return vec4(1);}\n"+fragment.substring(line);
    }
    private void closeDepth(){if(depthView!=null)depthView.close();if(depth!=null)depth.close();depth=null;depthView=null;}
    @Override public void close(){
        closeDepth();if(origins!=null)origins.close();origins=null;originCapacity=0;
        terrain.retire();water.retire();
    }
}
