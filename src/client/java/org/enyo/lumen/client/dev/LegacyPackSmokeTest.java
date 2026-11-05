package org.enyo.lumen.client.dev;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.file.*;
import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.enyo.lumen.client.render.VulkanPackRenderer;
import org.joml.Vector4f;
/** Uses original GLSL 130 source and reads every rendered pixel back from Vulkan. */
final class LegacyPackSmokeTest {
    static void run(Minecraft client){
        verifyCoverage(client,()->runOriginal(client));
    }
    private static void verifyCoverage(Minecraft client,Runnable next){
        try{
            Path directory=client.gameDirectory.toPath().resolve("shaderpacks"),root=directory.resolve("Legacy-Coverage-Proof/shaders");Files.createDirectories(root);
            String vertex="#version 130\nvarying vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=ftransform();}";
            Files.writeString(root.resolve("composite.vsh"),vertex.replace("gl_Position=ftransform();","gl_Position=ftransform();gl_Position.x=gl_Position.x*0.5-0.5;"));
            Files.writeString(root.resolve("composite.fsh"),"#version 130\n/* DRAWBUFFERS:0 */\nconst bool colortex0MipmapEnabled=true;void main(){gl_FragData[0]=vec4(1,0,0,1);}");
            Files.writeString(root.resolve("composite1.vsh"),vertex);
            Files.writeString(root.resolve("composite1.fsh"),"#version 130\n/* DRAWBUFFERS:1 */\nuniform sampler2D colortex0;void main(){gl_FragData[0]=texelFetch(colortex0,ivec2(gl_FragCoord.xy)/2,1);}");
            Files.writeString(root.resolve("composite2.csh"),"#version 430\nlayout(local_size_x=8,local_size_y=8) in;layout(rgba8) uniform writeonly image2D colorimg0;void main(){ivec2 p=ivec2(gl_GlobalInvocationID.xy);if(all(lessThan(p,imageSize(colorimg0))))imageStore(colorimg0,p,vec4(0,0,1,1));}");
            Files.writeString(root.resolve("final.vsh"),vertex);
            Files.writeString(root.resolve("final.fsh"),"#version 130\nuniform sampler2D colortex0,colortex1;void main(){vec4 c=texelFetch(colortex1,ivec2(gl_FragCoord.xy),0);if(any(greaterThan(abs(texelFetch(colortex0,ivec2(gl_FragCoord.xy)/2,1)-vec4(0,0,1,1)),vec4(.001))))c=vec4(0);gl_FragColor=c;}");
            var renderer=new VulkanPackRenderer(new ShaderPackRepository(directory).load("Legacy-Coverage-Proof"));
            verifyCoverageFrame(client,renderer,32,()->verifyCoverageFrame(client,renderer,64,()->verifyCoverageFrame(client,renderer,64,()->{
                renderer.close();LumenClient.LOGGER.info("LUMEN_COVERAGE_MIPS: PASS (partial vertex coverage preserves untouched pixels, compute invalidates sampled mips, repeated frame and resize)");next.run();
            })));
        }catch(Exception e){VulkanSmokeTest.fail(client,e);}
    }
    private static void verifyCoverageFrame(Minecraft client,VulkanPackRenderer renderer,int width,Runnable next){
        var scene=new TextureTarget("Partial coverage and mip proof",width,24,GpuFormat.RGBA8_UNORM,GpuFormat.D32_FLOAT);
        var encoder=RenderSystem.getDevice().createCommandEncoder();encoder.clearColorAndDepthTextures(scene.getColorTexture(),new Vector4f(0,1,0,1),scene.getDepthTexture(),.75);
        var context=org.enyo.lumen.client.render.FrameContext.empty();renderer.prepareFrame(scene,context);renderer.render(scene,context);
        VulkanSmokeTest.read(client,scene,data->{for(int y=0;y<24;y++)for(int x=0;x<width;x++){
            int offset=(y*width+x)*4;VulkanSmokeTest.check(data.get(offset)&255,x<width/2?255:0);
            VulkanSmokeTest.check(data.get(offset+1)&255,x<width/2?0:255);VulkanSmokeTest.check(data.get(offset+2)&255,0);VulkanSmokeTest.check(data.get(offset+3)&255,255);
        }},next);
    }
    private static void runOriginal(Minecraft client){
        try{
            org.enyo.lumen.client.render.LegacyMeshProof.verifySourceEncoder();
            verifyMixedAttachmentExtents();
            Path directory=client.gameDirectory.toPath().resolve("shaderpacks"),root=directory.resolve("Legacy-GPU-Test/shaders");Files.createDirectories(root);
            String vertex="#version 130\nvarying vec2 texcoord;void main(){texcoord=gl_MultiTexCoord0.xy;gl_Position=ftransform();}";
            Files.writeString(root.resolve("composite.vsh"),"#version 130\nvarying vec2 texcoord;void main(){texcoord=gl_MultiTexCoord0.xy;gl_Position=vec4(gl_Vertex.xy*2.0-1.0,0,1);}");Files.writeString(root.resolve("final.vsh"),vertex);
            Files.writeString(root.resolve("shaders.properties"),"variable.float.base=viewWidth/256\nuniform.float.blue=if(frameCounter>=0,base,0)\nuniform.int.enabled=2\nuniform.bool.active=true\nuniform.vec3.marker=vec3(0.25,0.5,0.75)\nuniform.float.zmarker=0.125\nflip.composite1.colortex0=false\nimage.counter=counterSampler red_integer r32ui unsigned_int true false 1 1\nimage.info=infoSampler rg_integer rg32ui unsigned_int true false 4\n");
            Files.writeString(root.resolve("prepare.csh"),"#version 430\nlayout(local_size_x=1) in;const ivec3 workGroups=ivec3(1,1,1);uniform int enabled;layout(r32ui) uniform uimage2D counter;layout(rg32ui) uniform uimage1D info;void main(){imageStore(counter,ivec2(0),uvec4(uint(enabled*32)));imageStore(info,2,uvec4(17,23,0,0));}");
            Files.writeString(root.resolve("deferred.csh"),"#version 430\nlayout(local_size_x=1) in;const ivec3 workGroups=ivec3(1,1,1);uniform sampler2D depthtex0;uniform sampler2D depthtex2;layout(r32ui) uniform coherent uimage2D counter;void main(){if(abs(texelFetch(depthtex0,ivec2(0),0).r-0.25)<0.001&&abs(texelFetch(depthtex2,ivec2(0),0).r-0.25)<0.001)imageAtomicAdd(counter,ivec2(0),16u);}");
            Files.writeString(root.resolve("composite1.vsh"),vertex);
            Files.writeString(root.resolve("composite1.fsh"),"#version 130\n/* DRAWBUFFERS:0 */\nvoid main(){gl_FragData[0]=vec4(0);}");
            Files.writeString(root.resolve("composite.fsh"),"#version 130\n/* DRAWBUFFERS:0 */\nuniform sampler2D colortex0;uniform float viewWidth,viewHeight;varying vec2 texcoord;void main(){gl_FragData[0]=texture2D(colortex0,texcoord).bgra;if(any(greaterThan(abs(texcoord-gl_FragCoord.xy/vec2(viewWidth,viewHeight)),vec2(0.0001))))gl_FragData[0]=vec4(0);}");
            Files.writeString(root.resolve("final.fsh"),"#version 130\nuniform sampler2D colortex0;uniform sampler2D depthtex0;uniform usampler2D counterSampler;uniform usampler1D infoSampler;uniform vec3 marker;uniform float zmarker;uniform float blue;uniform int enabled;uniform bool active;uniform float nightVision,darknessFactor,cloudHeight,endFlashIntensity;varying vec2 texcoord;void main(){vec4 color=texture2D(colortex0,texcoord);if(any(notEqual(texelFetch(infoSampler,2,0).rg,uvec2(17,23)))||abs(marker.z-0.75)>0.001||abs(zmarker-0.125)>0.001||texelFetch(counterSampler,ivec2(0),0).r!=80u||abs(nightVision-0.25)>0.001||abs(darknessFactor-0.5)>0.001||cloudHeight!=128.0||abs(endFlashIntensity-0.75)>0.001)color=vec4(0);gl_FragColor.rgb=vec3(color.r,color.g,texture2D(depthtex0,texcoord).r+(active&&enabled==2?blue:0));}");
            byte[] volume=new byte[16];java.util.Arrays.fill(volume,(byte)37);Files.write(root.resolve("volume.dat"),volume);
            Files.writeString(root.resolve("shaders.properties"),"texture.composite.rawVolume=volume.dat TEXTURE_3D R8 4 2 2 RED UNSIGNED_BYTE\n",StandardOpenOption.APPEND);
            Files.writeString(root.resolve("shaders.properties"),"image.startup=startupSampler red_integer r32ui unsigned_int false false 1 1\n",StandardOpenOption.APPEND);
            Files.writeString(root.resolve("setup.csh"),"#version 430\nlayout(local_size_x=1) in;const ivec3 workGroups=ivec3(1,1,1);layout(r32ui) uniform uimage2D startup;void main(){imageStore(startup,ivec2(0),uvec4(19));}");
            Files.writeString(root.resolve("begin.csh"),"#version 430\nlayout(local_size_x=1) in;const ivec3 workGroups=ivec3(1,1,1);layout(r32ui) uniform coherent uimage2D startup;void main(){imageAtomicAdd(startup,ivec2(0),1u);}");
            String finalSource=Files.readString(root.resolve("final.fsh")).replace("void main(){","uniform usampler2D startupSampler;uniform int frameCounter;uniform sampler3D rawVolume;void main(){").replace("gl_FragColor.rgb=","if(texelFetch(startupSampler,ivec2(0),0).r!=(frameCounter<2?20u:21u)||abs(texelFetch(rawVolume,ivec3(2,1,1),0).r-37.0/255.0)>0.001)color=vec4(0);gl_FragColor.rgb=");
            finalSource=finalSource.replace("gl_FragColor.rgb=","if(any(notEqual(texelFetch(rawVolume,ivec3(2,2,1),0),vec4(0)))||any(notEqual(texelFetch(rawVolume,ivec3(-1,0,0),0),vec4(0))))color=vec4(0);gl_FragColor.rgb=");
            finalSource=finalSource.replace("#version 130","#version 330\nlayout(location=0) out vec3 fixtureColor;")
                .replace("void main(){","uniform sampler2D shadowtex0,shadowcolor0;uniform sampler2DShadow shadowtex1;void main(){")
                .replace("gl_FragColor.rgb=","if(texelFetch(shadowtex0,ivec2(0),0).r!=1.0||texture(shadowtex1,vec3(0.5))!=1.0||texelFetch(shadowcolor0,ivec2(0),0).a!=1.0)color=vec4(0);fixtureColor=");
            Files.write(root.resolve("buffer.dat"),java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.nativeOrder()).putInt(23).array());
            Files.writeString(root.resolve("shaders.properties"),"bufferObject.0=4 true 1.0 1.0\nbufferObject.1=4 buffer.dat\nimage.viewport=viewportSampler RED R32F FLOAT true true 1.0 1.0\n",StandardOpenOption.APPEND);
            Files.writeString(root.resolve("prepare_a.csh"),"#version 430\nlayout(local_size_x=8,local_size_y=8) in;const int colortex2Format=R32UI;layout(r32ui) uniform writeonly uimage2D colorimg2;layout(std430,binding=0) buffer Proof{uint markerValue;uint pixels[];};layout(std430,binding=1) readonly buffer Initial{uint initialValue;};layout(r32ui) uniform uimage2D viewport;uniform sampler2D colortex0;uniform float viewWidth,viewHeight;void main(){if(all(lessThan(gl_GlobalInvocationID.xy,uvec2(viewWidth,viewHeight)))){imageStore(colorimg2,ivec2(gl_GlobalInvocationID.xy),uvec4(77));imageStore(viewport,ivec2(gl_GlobalInvocationID.xy),uvec4(0x3f800000u));}if(all(equal(gl_GlobalInvocationID,uvec3(0))))markerValue=all(equal(imageSize(viewport),ivec2(viewWidth,viewHeight)))&&all(equal(textureSize(colortex0,0),ivec2(viewWidth,viewHeight)))&&pixels.length()==int(viewWidth*viewHeight)-1&&initialValue==23u?19u:0u;}");
            finalSource=finalSource.replace("void main(){","layout(std430,binding=0) readonly buffer Proof{uint markerValue;};uniform usampler2D colortex2;uniform sampler2D colortex1;uniform sampler2D viewportSampler;void main(){").replace("fixtureColor=","if(any(notEqual(texelFetch(colortex1,ivec2(gl_FragCoord.xy),0),vec4(1)))||texelFetch(viewportSampler,ivec2(gl_FragCoord.xy),0).r!=1.0||markerValue!=19u||texelFetch(colortex2,ivec2(gl_FragCoord.xy),0).r!=77u)color=vec4(0);fixtureColor=");
            Files.writeString(root.resolve("final.fsh"),finalSource);
            var pack=new ShaderPackRepository(directory).load("Legacy-GPU-Test");var renderer=new VulkanPackRenderer(pack);
            verify(client,renderer,32,()->verify(client,renderer,64,()->verify(client,renderer,64,()->{
                renderer.close();
                try{LumenShaderManager.INSTANCE.select("Legacy-GPU-Test");LumenShaderManager.INSTANCE.reload();LumenShaderManager.INSTANCE.off();}
                catch(Exception e){VulkanSmokeTest.fail(client,e);return;}
                var proofScene=new TextureTarget("Legacy mesh attributes",24,24,GpuFormat.RGBA8_UNORM,null);
                try{
                    var proof=org.enyo.lumen.client.render.LegacyMeshProof.draw(pack,proofScene);
                    VulkanSmokeTest.read(client,proofScene,data->{for(int i=0;i<24*24;i++){
                        VulkanSmokeTest.check(data.get(i*4)&255,255);VulkanSmokeTest.check(data.get(i*4+1)&255,255);
                        VulkanSmokeTest.check(data.get(i*4+2)&255,128);VulkanSmokeTest.check(data.get(i*4+3)&255,255);
                    }},()->{try{proof.close();}catch(Exception e){VulkanSmokeTest.fail(client,e);return;}
                        verifyStamp(client,pack,false,()->verifyStamp(client,pack,true,()->verifySodiumBatch(client,pack,true,false,()->verifySodiumBatch(client,pack,false,false,()->verifySodiumBatch(client,pack,true,true,()->verifySodiumBatch(client,pack,false,true,()->verifyEntity(client,pack,()->verifyWind(client,()->{
                            GraphicsStagesSmokeTest.run(client,()->{
                                LumenClient.LOGGER.info("LUMEN_LEGACY_GPU: PASS (original GLSL, custom uniforms, compute, feedback, depth conversion, mesh attributes and exact vanilla/Sodium source-state stamps)");
                                LumenClient.LOGGER.info("LUMEN_GPU_SMOKE: PASS");client.stop();
                            });
                        }))))))));
                    });
                }catch(Exception e){VulkanSmokeTest.fail(client,e);}
            })));
        }catch(Exception e){VulkanSmokeTest.fail(client,e);}
    }
    private static void verifySodiumBatch(Minecraft client,org.enyo.lumen.client.pack.NativeShaderPack pack,boolean oldOrigin,boolean indirect,Runnable next){
        try{
            var scene=new TextureTarget("Sodium batch origin",24,24,GpuFormat.RGBA8_UNORM,null);
            var proof=org.enyo.lumen.client.render.LegacyMeshProof.drawSodiumBatch(pack,scene,oldOrigin,indirect);
            VulkanSmokeTest.read(client,scene,data->{int incorrect=0;for(int i=0;i<24*24;i++){
                boolean correct=(data.get(i*4)&255)==93&&(data.get(i*4+1)&255)==163&&(data.get(i*4+2)&255)==255&&Math.abs((data.get(i*4+3)&255)-128)<=1;
                if(!correct)incorrect++;
            }if(oldOrigin?incorrect==0:incorrect!=0)throw new AssertionError("Sodium "+(indirect?"indirect":"multi-draw")+" origin: "+incorrect+" incorrect pixels (old="+oldOrigin+", first="+(data.get(0)&255)+","+(data.get(1)&255)+","+(data.get(2)&255)+","+(data.get(3)&255)+")");},()->{
                try{proof.close();if(!oldOrigin)LumenClient.LOGGER.info("LUMEN_SODIUM_BATCH_ORIGIN: PASS ({}, both triangles, base vertex 7, old lookup fails)",indirect?"indirect":"multi-draw");next.run();}catch(Exception e){VulkanSmokeTest.fail(client,e);}
            });
        }catch(Exception e){VulkanSmokeTest.fail(client,e);}
    }
    private static void verifyEntity(Minecraft client,org.enyo.lumen.client.pack.NativeShaderPack pack,Runnable next){
        verifyEntity(client,pack,true,()->verifyEntity(client,pack,false,next));
    }
    private static void verifyEntity(Minecraft client,org.enyo.lumen.client.pack.NativeShaderPack pack,boolean oldOrigin,Runnable next){
        try{
            var scene=new TextureTarget("Entity quad origin",24,24,GpuFormat.RGBA8_UNORM,null);
            var proof=oldOrigin?org.enyo.lumen.client.render.LegacyMeshProof.drawEntityOldOrigin(pack,scene):org.enyo.lumen.client.render.LegacyMeshProof.drawEntity(pack,scene);
            VulkanSmokeTest.read(client,scene,data->{for(int i=0;i<24*24;i++){
                VulkanSmokeTest.check(data.get(i*4)&255,255);VulkanSmokeTest.check(data.get(i*4+1)&255,255);
                VulkanSmokeTest.check(data.get(i*4+2)&255,oldOrigin?64:128);VulkanSmokeTest.check(data.get(i*4+3)&255,oldOrigin?64:255);
            }},()->{try{proof.close();if(!oldOrigin)LumenClient.LOGGER.info("LUMEN_ENTITY_QUAD_ORIGIN: PASS (old lookup demonstrably borrows neighbouring UV/center; corrected indexed entity mesh at base vertex 5 is exact)");next.run();}catch(Exception e){VulkanSmokeTest.fail(client,e);}});
        }catch(Exception e){VulkanSmokeTest.fail(client,e);}
    }
    private static void verifyWind(Minecraft client,Runnable next){
        var file=Path.of(System.getProperty("user.home"),"Downloads","Solas Shader V3.7b","shaders","lib","pbr","waving.glsl");
        if(!Files.isRegularFile(file)){next.run();return;}
        try{
            var scene=new TextureTarget("Original Solas wind continuity",24,24,GpuFormat.RGBA8_UNORM,null);
            var proof=org.enyo.lumen.client.render.LegacyMeshProof.drawSolasWind(scene);
            VulkanSmokeTest.read(client,scene,data->{for(int i=0;i<24*24;i++){
                VulkanSmokeTest.check(data.get(i*4)&255,0);VulkanSmokeTest.check(data.get(i*4+1)&255,255);
                VulkanSmokeTest.check(data.get(i*4+2)&255,0);VulkanSmokeTest.check(data.get(i*4+3)&255,255);
            }},()->{try{proof.close();LumenClient.LOGGER.info("LUMEN_SOLAS_WIND: PASS (six tall plants, fixed roots, matching half seams, solid blockstates stay fixed across 24 wind times)");next.run();}catch(Exception e){VulkanSmokeTest.fail(client,e);}});
        }catch(Exception e){VulkanSmokeTest.fail(client,e);}
    }
    private static void verifyStamp(Minecraft client,org.enyo.lumen.client.pack.NativeShaderPack pack,boolean sodium,Runnable next){
        try{
            var scene=new TextureTarget("Legacy source-state stamp "+sodium,24,24,GpuFormat.RGBA8_UNORM,null);
            var proof=org.enyo.lumen.client.render.LegacyMeshProof.drawStamp(pack,scene,sodium);
            VulkanSmokeTest.read(client,scene,data->{for(int i=0;i<24*24;i++){
                VulkanSmokeTest.check(data.get(i*4)&255,93);VulkanSmokeTest.check(data.get(i*4+1)&255,163);
                VulkanSmokeTest.check(data.get(i*4+2)&255,sodium?255:44);VulkanSmokeTest.check(data.get(i*4+3)&255,sodium?128:236);
            }},()->{try{proof.close();next.run();}catch(Exception e){VulkanSmokeTest.fail(client,e);}});
        }catch(Exception e){VulkanSmokeTest.fail(client,e);}
    }
    private static void verifyMixedAttachmentExtents(){
        var large=new TextureTarget("Legacy larger attachment",16,16,GpuFormat.RGBA8_UNORM,null);
        var small=new TextureTarget("Legacy smaller attachment",8,8,GpuFormat.RGBA8_UNORM,null);
        try{
            var descriptor=com.mojang.renderpearl.api.commands.RenderPassDescriptor.builder(()->"Legacy mixed attachment extents")
                .withColorAttachment(large.getColorTextureView(),java.util.Optional.of(new Vector4f(.25f)))
                .withColorAttachment(small.getColorTextureView(),java.util.Optional.of(new Vector4f(.5f)))
                .withRenderArea(new com.mojang.renderpearl.api.commands.RenderPass.RenderArea(0,0,16,16));
            try(var pass=org.enyo.lumen.client.render.LegacyRenderArea.create(RenderSystem.getDevice().createCommandEncoder(),descriptor)){
                var area=org.enyo.lumen.client.render.LegacyRenderArea.intersect(descriptor.build()).renderArea();if(area.width()!=8||area.height()!=8)throw new AssertionError("Legacy framebuffer area did not intersect attachments");
            }
        }finally{large.destroyBuffers();small.destroyBuffers();}
    }
    private static void verify(Minecraft client,VulkanPackRenderer renderer,int width,Runnable next){
        var scene=new TextureTarget("Legacy shaderpack proof",width,24,GpuFormat.RGBA8_UNORM,com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
        RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(scene.getColorTexture(),new Vector4f(.25f,.5f,.75f,1),scene.getDepthTexture(),.75);
        var context=org.enyo.lumen.client.render.FrameContext.empty();context.nativeEffects().set(.25f,.5f,.75f,128);
        renderer.prepareFrame(scene,context);renderer.captureOpaque(scene);renderer.captureOpaque(scene);
        renderer.captureWorld(scene);
        for(float hand:new float[]{0,.5f}){
            RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(scene.getDepthTexture(),hand);
            renderer.captureHand(scene);
            var image=renderer.originalDepthTexture("LegacyDepth");
            var read=RenderSystem.getDevice().createBuffer(()->"Merged legacy depth proof",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ,(long)width*24*4);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(image,read,0,()->{
                try(var mapped=read.map(true,false)){
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());float expected=hand>0?1-hand:.25f;
                    for(int i=0;i<width*24;i++){float value=data.getFloat(i*4);if(!Float.isFinite(value)||Math.abs(value-expected)>1e-6)throw new AssertionError("Merged world/hand legacy depth mismatch");}
                }catch(Throwable failure){VulkanSmokeTest.fail(client,new Exception(failure));}finally{read.close();}
            },0);
        }
        RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(scene.getDepthTexture(),.75);
        renderer.render(scene,context);
        VulkanSmokeTest.read(client,scene,data->{for(int i=0;i<width*24;i++){
            VulkanSmokeTest.check(data.get(i*4)&255,191);VulkanSmokeTest.check(data.get(i*4+1)&255,128);
            VulkanSmokeTest.check(data.get(i*4+2)&255,64+width);VulkanSmokeTest.check(data.get(i*4+3)&255,255);
        }},next);
    }
}
