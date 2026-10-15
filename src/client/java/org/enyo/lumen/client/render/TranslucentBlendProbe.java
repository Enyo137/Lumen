package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.*;import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.blaze3d.pipeline.*;import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.blaze3d.systems.*;import com.mojang.renderpearl.api.commands.*;import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.textures.*;
import java.util.*;
import net.minecraft.resources.Identifier;

/** Development GPU proof: HDR accumulation and multiplicative transmission commute. */
public final class TranslucentBlendProbe {
    private TranslucentBlendProbe() { }
    public static void verify(java.util.function.Consumer<Throwable> complete) {
        for(boolean reverse:new boolean[]{false,true}) {
            var device=RenderSystem.getDevice();
            int usage=GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_COPY_DST;
            var accum=device.createTexture("OIT accumulation proof",usage,GpuFormat.RGBA16_FLOAT,1,1,1,1);
            var reveal=device.createTexture("OIT revealage proof",usage,GpuFormat.R16_FLOAT,1,1,1,1);
            var accumView=device.createTextureView(accum);var revealView=device.createTextureView(reveal);
            var encoder=device.createCommandEncoder();
            encoder.clearColorTexture(accum,new org.joml.Vector4f(0));encoder.clearColorTexture(reveal,new org.joml.Vector4f(1));
            List<RenderPipeline> pipelines=new ArrayList<>();List<Identifier> ids=new ArrayList<>();
            for(int i=0;i<2;i++) {
                String path="blend_probe_"+Long.toUnsignedString(System.nanoTime())+"_"+i;
                var vertex=Identifier.fromNamespaceAndPath("lumen",path+"/vertex");var fragment=Identifier.fromNamespaceAndPath("lumen",path+"/fragment");
                ids.add(vertex);ids.add(fragment);
                var builder=RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("lumen",path)).withVertexShader(vertex).withFragmentShader(fragment)
                        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false)
                        .withColorTargetState(0,new ColorTargetState(TranslucentShader.blend("add"),GpuFormat.RGBA16_FLOAT,ColorTargetState.WRITE_ALL))
                        .withColorTargetState(1,new ColorTargetState(TranslucentShader.blend("revealage"),GpuFormat.R16_FLOAT,ColorTargetState.WRITE_ALL));
                var pipeline=TranslucentShader.build(builder);pipelines.add(pipeline);
                String body=i==0?"accumulation=vec4(0.75,0.0,0.0,0.25);revealage=0.25;":"accumulation=vec4(0.0,0.0,2.0,0.5);revealage=0.5;";
                String source="#version 450\n#define LUMEN_NATIVE 1\nlayout(location=0) out vec4 accumulation;layout(location=1) out float revealage;void main(){"+body+"}";
                try{NativePipelines.compile(pipeline,()->new LumenPipelineBuilder.Sources(ShaderProgram.FULLSCREEN_VERTEX,source,List.of()));}
                catch(RuntimeException failure){throw new AssertionError("OIT blend proof did not compile",failure);}
            }
            try(var pass=encoder.createRenderPass(RenderPassDescriptor.builder(()->"OIT order proof").withColorAttachment(accumView).withColorAttachment(revealView).withRenderArea(new RenderPass.RenderArea(0,0,1,1)).build())) {
                pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(pipelines.get(reverse?1:0)));pass.draw(3,1,0,0);
                pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(pipelines.get(reverse?0:1)));pass.draw(3,1,0,0);
            }
            var buffer=device.createBuffer(()->"OIT order readback",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,16);
            encoder.copyTextureToBuffer(accum,buffer,0,()->{},0);
            encoder.copyTextureToBuffer(reveal,buffer,8,()->{
                Throwable error=null;
                try(var mapped=buffer.map(true,false)) {
                    var bytes=mapped.data().order(java.nio.ByteOrder.nativeOrder());float[] expected={0.75f,0,2,0.75f,0.375f};
                    for(int i=0;i<5;i++)if(Math.abs(Float.float16ToFloat(bytes.getShort(i*2))-expected[i])>0.002)throw new AssertionError("Independent HDR/add/revealage/order mismatch: reverse="+reverse+", channel="+i+", actual="+Float.float16ToFloat(bytes.getShort(i*2))+", expected="+expected[i]);
                }catch(Throwable t){error=t;}finally {
                    buffer.close();accumView.close();revealView.close();accum.close();reveal.close();
                    pipelines.forEach(NativePipelines::retire);
                }
                complete.accept(error);
            },0);
        }
    }
}
