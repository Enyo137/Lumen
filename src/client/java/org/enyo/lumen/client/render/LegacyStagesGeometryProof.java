package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.nio.*;
import java.util.*;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Exercises the live entity adapter and final-stage depth conversion on a native mesh. */
public final class LegacyStagesGeometryProof {
    private LegacyStagesGeometryProof() { }
    public static AutoCloseable draw(NativeShaderPack pack,TextureTarget scene){
        var draw=new LegacyDraw(pack,"gbuffers_entities",List.of("colortex0"),false,false,-1,11);
        String nativeSource="""
            #version 450
            in vec3 Position;
            const mat4 ModelViewMat=mat4(1),ProjMat=mat4(1);
            void main(){gl_Position=vec4(Position,1);}
            """;
        String vertex=draw.vertexSource(nativeSource,DefaultVertexFormat.POSITION,false,false);
        String fragment=draw.fragmentSource();
        var program=new ShaderProgram("legacy_geometry_stages_proof",vertex,fragment,List.of(),List.of(GpuFormat.RGBA8_UNORM,GpuFormat.RGBA8_UNORM),true,null,true,DefaultVertexFormat.POSITION);
        draw.registerStages(program.pipeline);program.compile();
        var uniforms=new FrameUniforms();uniforms.configure(pack);var context=FrameContext.empty();
        uniforms.update(context,scene.width,scene.height,false);uniforms.updateLegacy(context,null);uniforms.updatePass(scene.width,scene.height,-1);
        var data=ByteBuffer.allocateDirect(36).order(ByteOrder.nativeOrder());for(float value:new float[]{-1,-1,-.5f,3,-1,-.5f,-1,3,-.5f})data.putFloat(value);data.flip();
        var vertices=RenderSystem.getDevice().createBuffer(()->"Legacy graphics-stage entity mesh",GpuBuffer.USAGE_VERTEX,data);
        var material=new TextureTarget("Legacy graphics-stage entity attachment",scene.width,scene.height,GpuFormat.RGBA8_UNORM,null);
        var descriptor=com.mojang.renderpearl.api.commands.RenderPassDescriptor.builder(()->"Legacy entity stage chain")
            .withColorAttachment(scene.getColorTextureView(),Optional.of(new org.joml.Vector4f()))
            .withColorAttachment(material.getColorTextureView())
            .withRenderArea(new com.mojang.renderpearl.api.commands.RenderPass.RenderArea(0,0,scene.width,scene.height));
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(descriptor.build())){
            pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(program.pipeline));uniforms.bind(pass);pass.setVertexBuffer(0,vertices.slice());pass.draw(3,1,0,0);
        }
        return ()->{program.retire();vertices.close();material.destroyBuffers();uniforms.close();};
    }
}
