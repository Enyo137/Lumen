package org.enyo.lumen.client.dev;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.file.*;
import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.*;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.enyo.lumen.client.render.*;
import org.joml.Vector4f;

/** GPU proof that extra stages execute, bind their own resources, survive resize and cache clears. */
final class GraphicsStagesSmokeTest {
    private GraphicsStagesSmokeTest() { }
    static void run(Minecraft client,Runnable next){run(client,0,next);}
    private static void run(Minecraft client,int variant,Runnable next){
        if(variant==3){verifyGeometry(client,()->{LumenClient.LOGGER.info("LUMEN_GRAPHICS_STAGES_GPU: PASS (geometry, tessellation, five-stage pipelines, native entity adapter and final-stage depth, stage-only matrix uniforms and samplers, resize and recompilation)");next.run();});return;}
        try{
            var directory=client.gameDirectory.toPath().resolve("shaderpacks");String name="Legacy-Stages-GPU-"+variant;
            Path root=directory.resolve(name).resolve("shaders");Files.createDirectories(root);
            Files.writeString(root.resolve("final.vsh"),"#version 330\nout vec3 uv;void main(){uv=vec3(.25,.5,.75);gl_Position=ftransform();}");
            if(variant!=0){
                Files.writeString(root.resolve("final.tcs"),"""
                    #version 400
                    layout(vertices=3) out;
                    in vec3 uv[];out vec3 controlColor[];uniform mat3 transform;
                    void main(){controlColor[gl_InvocationID]=transform*uv[gl_InvocationID];gl_out[gl_InvocationID].gl_Position=gl_in[gl_InvocationID].gl_Position;
                    if(gl_InvocationID==0){gl_TessLevelOuter[0]=1;gl_TessLevelOuter[1]=1;gl_TessLevelOuter[2]=1;gl_TessLevelInner[0]=1;}}
                    """);
                String evaluation="""
                    #version 400
                    layout(triangles,equal_spacing,ccw) in;
                    in vec3 controlColor[];out vec3 uv;
                    void main(){uv=(controlColor[0]*gl_TessCoord.x+controlColor[1]*gl_TessCoord.y+controlColor[2]*gl_TessCoord.z)*.5;
                    gl_Position=gl_in[0].gl_Position*gl_TessCoord.x+gl_in[1].gl_Position*gl_TessCoord.y+gl_in[2].gl_Position*gl_TessCoord.z;}
                    """;
                if(variant==1)evaluation=evaluation.replace("void main(){","uniform mat4 adjustment;uniform sampler2D stageTexture;void main(){")
                    .replace("gl_Position=","uv=(adjustment*vec4(uv,1)).rgb;uv.r+=texelFetch(stageTexture,ivec2(0),0).r*.5;gl_Position=");
                Files.writeString(root.resolve("final.tes"),evaluation);
            }
            if(variant!=1)Files.writeString(root.resolve("final.gsh"),"""
                #version 400
                layout(triangles) in;layout(triangle_strip,max_vertices=3) out;
                in vec3 uv[];out vec3 color;uniform mat4 adjustment;uniform sampler2D stageTexture;
                void main(){for(int i=0;i<3;i++){color=(adjustment*vec4(uv[i],1)).rgb;color.r+=texelFetch(stageTexture,ivec2(0),0).r*.5;
                gl_Position=gl_in[i].gl_Position;EmitVertex();}EndPrimitive();}
                """);
            Files.writeString(root.resolve("final.fsh"),"#version 330\nin vec3 "+(variant==1?"uv":"color")+";void main(){gl_FragColor=vec4("+(variant==1?"uv":"color")+",1);}");
            var image=new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_ARGB);image.setRGB(0,0,0xff400000);
            javax.imageio.ImageIO.write(image,"png",root.resolve("stage.png").toFile());
            Files.writeString(root.resolve("shaders.properties"),"uniform.mat3.transform=mat3(2)\nuniform.mat4.adjustment=mat4(1)\ntexture.final.stageTexture=stage.png\n");
            var pack=new ShaderPackRepository(directory).load(name);var renderer=new VulkanPackRenderer(pack);
            verify(client,renderer,24,()->{
                org.enyo.lumen.client.render.NativePipelines.reloaded(); // Lumen pipelines recompile, as after a resource reload.
                verify(client,renderer,40,()->{renderer.close();
                    try{
                        LumenShaderManager.INSTANCE.select(name);LumenShaderManager.INSTANCE.toggle();
                        if(!LumenShaderManager.INSTANCE.selectedPack().isBlank())throw new AssertionError("Toggle did not disable shaders");
                        LumenShaderManager.INSTANCE.toggle();
                        if(!name.equals(LumenShaderManager.INSTANCE.selectedPack()))throw new AssertionError("Toggle did not restore selected pack");
                        LumenShaderManager.INSTANCE.reload();LumenShaderManager.INSTANCE.off();
                        run(client,variant+1,next);
                    }catch(Exception error){VulkanSmokeTest.fail(client,error);}
                });
            });
        }catch(Exception error){VulkanSmokeTest.fail(client,error);}
    }
    private static void verify(Minecraft client,VulkanPackRenderer renderer,int width,Runnable next){
        var scene=new TextureTarget("Extended shader stages GPU proof",width,24,GpuFormat.RGBA8_UNORM,com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
        RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(scene.getColorTexture(),new Vector4f(0,0,0,1),scene.getDepthTexture(),.75);
        var context=FrameContext.empty();renderer.prepareFrame(scene,context);renderer.captureOpaque(scene);renderer.render(scene,context);
        VulkanSmokeTest.read(client,scene,data->{for(int i=0;i<width*24;i++){
            VulkanSmokeTest.check(data.get(i*4)&255,96);VulkanSmokeTest.check(data.get(i*4+1)&255,128);
            VulkanSmokeTest.check(data.get(i*4+2)&255,191);VulkanSmokeTest.check(data.get(i*4+3)&255,255);
        }},next);
    }
    private static void verifyGeometry(Minecraft client,Runnable next){
        try{
            var directory=client.gameDirectory.toPath().resolve("shaderpacks");var root=directory.resolve("Legacy-Entity-Stages-GPU/shaders");Files.createDirectories(root);
            Files.writeString(root.resolve("final.vsh"),"#version 330\nvoid main(){gl_Position=ftransform();}");
            Files.writeString(root.resolve("final.fsh"),"#version 330\nvoid main(){gl_FragColor=vec4(1);}");
            Files.writeString(root.resolve("gbuffers_entities.vsh"),"#version 330\nout vec3 uv;void main(){uv=vec3(.25,.5,.75);gl_Position=gl_Vertex;}");
            Files.writeString(root.resolve("gbuffers_entities.tcs"),"#version 400\nlayout(vertices=3) out;in vec3 uv[];out vec3 controlColor[];void main(){controlColor[gl_InvocationID]=uv[gl_InvocationID];gl_out[gl_InvocationID].gl_Position=gl_in[gl_InvocationID].gl_Position;if(gl_InvocationID==0){gl_TessLevelOuter[0]=1;gl_TessLevelOuter[1]=1;gl_TessLevelOuter[2]=1;gl_TessLevelInner[0]=1;}}");
            Files.writeString(root.resolve("gbuffers_entities.tes"),"#version 400\nlayout(triangles,equal_spacing,ccw) in;in vec3 controlColor[];out vec3 uv;void main(){uv=controlColor[0]*gl_TessCoord.x+controlColor[1]*gl_TessCoord.y+controlColor[2]*gl_TessCoord.z;gl_Position=gl_in[0].gl_Position*gl_TessCoord.x+gl_in[1].gl_Position*gl_TessCoord.y+gl_in[2].gl_Position*gl_TessCoord.z;}");
            Files.writeString(root.resolve("gbuffers_entities.gsh"),"#version 400\nlayout(triangles) in;layout(triangle_strip,max_vertices=3) out;in vec3 uv[];out vec3 color;void main(){for(int i=0;i<3;i++){color=uv[i];gl_Position=gl_in[i].gl_Position;gl_Position.z+=.25;EmitVertex();}EndPrimitive();}");
            Files.writeString(root.resolve("gbuffers_entities.fsh"),"#version 330\nin vec3 color;uniform vec4 entityColor;void main(){gl_FragColor=vec4(color.rg,gl_FragCoord.z+entityColor.a*.01,1);}");
            var pack=new ShaderPackRepository(directory).load("Legacy-Entity-Stages-GPU");
            var scene=new TextureTarget("Native original entity stage proof",24,24,GpuFormat.RGBA8_UNORM,null);
            var proof=LegacyStagesGeometryProof.draw(pack,scene);
            VulkanSmokeTest.read(client,scene,data->{for(int i=0;i<24*24;i++){
                VulkanSmokeTest.check(data.get(i*4)&255,64);VulkanSmokeTest.check(data.get(i*4+1)&255,128);
                VulkanSmokeTest.check(data.get(i*4+2)&255,96);VulkanSmokeTest.check(data.get(i*4+3)&255,255);
            }},()->{try{proof.close();next.run();}catch(Exception error){VulkanSmokeTest.fail(client,error);}});
        }catch(Exception error){VulkanSmokeTest.fail(client,error);}
    }
}
