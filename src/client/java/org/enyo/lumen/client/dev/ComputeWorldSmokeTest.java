package org.enyo.lumen.client.dev;

import com.mojang.blaze3d.pipeline.TextureTarget;
import java.util.concurrent.atomic.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import org.enyo.lumen.client.*;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.enyo.lumen.client.render.*;

/** Full-volume CPU reference plus actual terrain-fragment image stores and lighting. */
public final class ComputeWorldSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if(!FabricLoader.getInstance().isDevelopmentEnvironment()||!Boolean.getBoolean("lumen.computeSmokeTest"))return;
        var error=new AtomicReference<Throwable>();var done=new AtomicInteger();
        float[] reference=reference();
        var syntheticRenderer=new AtomicReference<VulkanPackRenderer>();var syntheticScene=new AtomicReference<TextureTarget>();
        context.runOnClient(client->{
            try {
                if(!VulkanPackRenderer.isVulkan())throw new AssertionError("Compute needs real Vulkan");
                installAtomicProbe(client.gameDirectory.toPath().resolve("shaderpacks"));
                var pack=new ShaderPackRepository(client.gameDirectory.toPath().resolve("shaderpacks")).load("Lumen-Voxels-Probe");
                var renderer=new VulkanPackRenderer(pack);var scene=new TextureTarget("Compute GPU fixture",32,32,com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM,com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
                syntheticRenderer.set(renderer);syntheticScene.set(scene);
                renderer.render(scene);
                renderer.compute().readImage("voxel",data->{
                    try {for(int i=0;i<16384;i++) {
                        int x=i%32,y=(i/32)%16,z=i/512;
                        int expected=x==20?1:x==12&&y==8&&z==16?2:x==8&&y==8&&z==16?3:0;
                        if(Byte.toUnsignedInt(data.get(i))!=expected)throw new AssertionError("R8_UINT volume/clear mismatch at "+i);
                    }}catch(Throwable t){error.set(t);}finally{done.incrementAndGet();}
                });
                renderer.compute().readImage("lightA",data->{
                    try {for(int i=0;i<16384;i++)for(int c=0;c<3;c++) {
                        float actual=Float.float16ToFloat(data.getShort(i*8+c*2));
                        if(Math.abs(actual-reference[i*3+c])>0.01)throw new AssertionError("Flood-fill/barrier mismatch at "+i+" channel "+c+": "+actual+" expected "+reference[i*3+c]);
                    }}catch(Throwable t){error.set(t);}finally{done.incrementAndGet();}
                });
            }catch(Throwable t){error.set(t);done.set(2);}
        });
        context.waitFor(client->done.get()==2,400);if(error.get()!=null)throw new AssertionError("Synthetic compute test failed",error.get());
        verifyCounter(context,syntheticRenderer.get(),48);
        verifySlice(context,syntheticRenderer.get(),reference);
        verifyLinear(context,syntheticRenderer.get(),reference);
        context.runOnClient(client->syntheticRenderer.get().render(syntheticScene.get()));
        verifyCounter(context,syntheticRenderer.get(),96);
        context.runOnClient(client->{syntheticRenderer.get().resetHistory();syntheticRenderer.get().render(syntheticScene.get());});
        verifyCounter(context,syntheticRenderer.get(),48);
        context.runOnClient(client->{syntheticScene.get().resize(48,24);syntheticRenderer.get().render(syntheticScene.get());});
        verifyCounter(context,syntheticRenderer.get(),48);
        context.runOnClient(client->syntheticRenderer.get().render(syntheticScene.get(),camera(1)));
        verifyCounter(context,syntheticRenderer.get(),96);
        context.runOnClient(client->syntheticRenderer.get().render(syntheticScene.get(),camera(100)));
        verifyCounter(context,syntheticRenderer.get(),48);
        context.runOnClient(client->{syntheticRenderer.get().close();syntheticScene.get().destroyBuffers();});
        LumenClient.LOGGER.info("Compute reference: complete 3D flood fill, sampler3D slice, trilinear filtering, R32_UINT atomics, persistence, reset, camera movement/teleport and resize verified");
        try(var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var origin=context.computeOnClient(client->client.player.blockPosition());
            world.getServer().runOnServer(server->{
                for(int x=-4;x<=4;x++)for(int z=-2;z<=7;z++)server.overworld().setBlock(origin.offset(x,-1,z),Blocks.STONE.defaultBlockState(),3);
                server.overworld().setBlock(origin.offset(0,0,3),Blocks.GLOWSTONE.defaultBlockState(),3);
                server.overworld().setBlock(origin.offset(48,0,0),Blocks.GLOWSTONE.defaultBlockState(),3);
                server.overworld().setBlock(origin.offset(1,0,3),Blocks.WATER.defaultBlockState(),3);
                server.overworld().setBlock(origin.offset(2,0,3),Blocks.OAK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED,true),3);
            });
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
            var materialProof=context.computeOnClient(client->{try{return new LegacyMaterialProof(origin);}catch(Exception e){throw new AssertionError(e);}});
            verifyLegacyMaterials(context,materialProof,true,10003);
            world.getServer().runOnServer(server->server.overworld().setBlock(origin.offset(0,0,3),Blocks.STONE.defaultBlockState(),3));
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();context.waitTicks(2);
            verifyLegacyMaterials(context,materialProof,false,10002);
            context.runOnClient(client->materialProof.close());
            world.getServer().runOnServer(server->server.overworld().setBlock(origin.offset(0,0,3),Blocks.GLOWSTONE.defaultBlockState(),3));
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
            context.runOnClient(client->{try {
                client.player.setYRot(0);client.player.setXRot(20);
                LumenShaderManager.INSTANCE.select("Lumen-Voxels");LumenShaderManager.INSTANCE.profile("WORLD");
            }catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(20);verifyWorld(context);context.takeScreenshot("lumen-voxel-world");
            var reload=context.computeOnClient(client->client.reloadResourcePacks());
            context.waitFor(client->reload.isDone(),400);reload.join();context.waitFor(client->client.gui.overlay()==null,400);
            context.waitTicks(10);verifyWorld(context);
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.reload();}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(10);verifyWorld(context);
            world.getServer().runOnServer(server->server.overworld().setBlock(origin.offset(0,0,3),Blocks.AIR.defaultBlockState(),3));
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();context.waitTicks(10);
            verifyRemoved(context);
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
        }
        LumenClient.LOGGER.info("LUMEN_COMPUTE_SMOKE: PASS (R8_UINT/3D RGBA16_FLOAT, 8x8x8 compute, CPU-reference flood fill, barriers, HDR, geometry voxel writes, reload, light removal and Off)");
    }
    private static void verifyWorld(ClientGameTestContext context) { readWorld(context,false); }
    private static void verifyLegacyMaterials(ClientGameTestContext context,LegacyMaterialProof proof,boolean reset,int center){
        var done=new AtomicBoolean();var failure=new AtomicReference<Throwable>();
        context.runOnClient(client->proof.read(reset,values->{
            try{float[] expected={10002,center,10003,10004,10004,10005,10004,-1,10304,-1,10002,1,0,15,14,0};for(int i=0;i<expected.length;i++)if(values[i]!=expected[i])throw new AssertionError("Legacy material channel "+i+": "+values[i]+" expected "+expected[i]);}
            catch(Throwable t){failure.set(t);}finally{done.set(true);}
        },t->{failure.set(t);done.set(true);}));
        context.waitFor(client->done.get(),400);if(failure.get()!=null)throw new AssertionError("Legacy GPU material lookup failed",failure.get());
        LumenClient.LOGGER.info("Legacy GPU material IDs: blockstates, distant loaded section, fractional camera and dirty update verified (reset={})",reset);
    }
    private static FrameContext camera(double x) {
        var f=FrameContext.empty();
        return new FrameContext(f.projection(),f.view(),new org.joml.Vector3d(x,0,0),f.dimension(),null,f.gameTicks(),f.rain(),f.thunder(),f.sunAngle(),f.moonAngle(),f.starAngle(),f.moonPhase(),f.skyColor(),f.starBrightness(),f.fogColor(),f.fogDistances(),f.farPlane(),f.fluid(),f.jitter());
    }
    private static void verifyCounter(ClientGameTestContext context,VulkanPackRenderer renderer,int expected) {
        var done=new AtomicBoolean();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->renderer.compute().readImage("counter",data->{
            try {for(int i=0;i<16;i++)if(data.getInt(i*4)!=(i==0?expected:0))throw new AssertionError("Atomic/persistent/reset mismatch: "+data.getInt(i*4)+" expected "+expected);}
            catch(Throwable t){error.set(t);}finally{done.set(true);}
        }));
        context.waitFor(client->done.get(),400);if(error.get()!=null)throw new AssertionError(error.get());
    }
    private static void verifySlice(ClientGameTestContext context,VulkanPackRenderer renderer,float[] reference) {
        var done=new AtomicBoolean();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->{
            var texture=renderer.targetTexture("slice");var device=com.mojang.blaze3d.systems.RenderSystem.getDevice();
            var buffer=device.createBuffer(()->"Compute slice readback",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ,32*32*8);
            device.createCommandEncoder().copyTextureToBuffer(texture,buffer,0,()->{
                try(var mapped=buffer.map(true,false)) {
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());
                    for(int z=0;z<32;z++)for(int x=0;x<32;x++)for(int c=0;c<3;c++) {
                        float actual=Float.float16ToFloat(data.getShort((z*32+x)*8+c*2));float expected=reference[(z*512+8*32+x)*3+c];
                        if(Math.abs(actual-expected)>0.01)throw new AssertionError("3D graphics sampler/barrier mismatch");
                    }
                }catch(Throwable t){error.set(t);}finally{buffer.close();done.set(true);}
            },0);
        });
        context.waitFor(client->done.get(),400);if(error.get()!=null)throw new AssertionError(error.get());
    }
    private static void installAtomicProbe(java.nio.file.Path packs)throws Exception {
        var original=packs.resolve("Lumen-Voxels"); var copy=packs.resolve("Lumen-Voxels-Probe");
        try(var paths=java.nio.file.Files.walk(original)) {
            for(var path:paths.toList()) {var target=copy.resolve(original.relativize(path));if(java.nio.file.Files.isDirectory(path))java.nio.file.Files.createDirectories(target);else java.nio.file.Files.copy(path,target,java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
        }
        var json=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(copy.resolve("lumen.json"))).getAsJsonObject();
        var image=new com.google.gson.JsonObject();image.addProperty("format","R32_UINT");image.addProperty("width",4);image.addProperty("height",4);image.addProperty("persistent",true);
        json.getAsJsonObject("images").add("counter",image);
        var linearTarget=com.google.gson.JsonParser.parseString("{\"format\":\"RGBA16_FLOAT\",\"width\":1,\"height\":1}");
        json.getAsJsonObject("targets").add("linearProbe",linearTarget);
        json.getAsJsonArray("passes").add(com.google.gson.JsonParser.parseString("{\"name\":\"linearProbe\",\"vertex\":\"shaders/post.vert\",\"fragment\":\"shaders/linear.frag\",\"outputs\":[\"linearProbe\"]}"));
        var pass=com.google.gson.JsonParser.parseString("{\"name\":\"atomicProbe\",\"compute\":\"shaders/atomic.comp\",\"groups\":[1,1,1],\"iterations\":3,\"reads\":[\"counter\"],\"writes\":[\"counter\"]}");
        json.getAsJsonArray("passes").add(pass);
        java.nio.file.Files.writeString(copy.resolve("lumen.json"),json.toString());
        java.nio.file.Files.writeString(copy.resolve("shaders/atomic.comp"),"#version 450\nlayout(local_size_x=4,local_size_y=4,local_size_z=1) in; void main(){ imageAtomicAdd(LumenImage_counter,ivec2(0),1u); }");
        java.nio.file.Files.writeString(copy.resolve("shaders/linear.frag"),"#version 450\nlayout(location=0) out vec4 color; void main(){ color=textureLod(LumenVolume_lightA,vec3(13.0,8.5,16.5)/vec3(textureSize(LumenVolume_lightA,0)),0.0); }");
    }
    private static void verifyLinear(ClientGameTestContext context,VulkanPackRenderer renderer,float[] reference) {
        var done=new AtomicBoolean();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->{
            var device=com.mojang.blaze3d.systems.RenderSystem.getDevice();
            var buffer=device.createBuffer(()->"Trilinear readback",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ,8);
            device.createCommandEncoder().copyTextureToBuffer(renderer.targetTexture("linearProbe"),buffer,0,()->{
                try(var mapped=buffer.map(true,false)) {
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());
                    for(int c=0;c<3;c++) {
                        float expected=(reference[(16*512+8*32+12)*3+c]+reference[(16*512+8*32+13)*3+c])*0.5f;
                        if(Math.abs(Float.float16ToFloat(data.getShort(c*2))-expected)>0.01)throw new AssertionError("3D trilinear filtering mismatch");
                    }
                }catch(Throwable t){error.set(t);}finally{buffer.close();done.set(true);}
            },0);
        });
        context.waitFor(client->done.get(),400);if(error.get()!=null)throw new AssertionError(error.get());
    }
    private static void verifyRemoved(ClientGameTestContext context) { readWorld(context,true); }
    private static void readWorld(ClientGameTestContext context,boolean removed) {
        var error=new AtomicReference<Throwable>();var done=new AtomicInteger();
        context.runOnClient(client->{
            var renderer=LumenShaderManager.INSTANCE.activeRenderer();
            if(renderer==null)throw new AssertionError("Voxel pack disabled: "+LumenShaderManager.INSTANCE.status());
            renderer.compute().readImage("voxel",data->{try {
                int solid=0,lamps=0;for(int i=0;i<16384;i++){int id=Byte.toUnsignedInt(data.get(i));if(id==1)solid++;if(id==2)lamps++;}
                if(solid<10||(!removed&&lamps==0)||(removed&&lamps!=0))throw new AssertionError("Terrain voxel stores/clear failed: solid="+solid+" lamps="+lamps);
                LumenClient.LOGGER.info("Voxel geometry: solid={}, lamps={}",solid,lamps);
            }catch(Throwable t){error.set(t);}finally{done.incrementAndGet();}});
            renderer.compute().readImage("lightA",data->{try {
                int lit=0;float peak=0;for(int i=0;i<16384;i++){float value=Float.float16ToFloat(data.getShort(i*8));if(value>0)lit++;peak=Math.max(peak,value);}
                if(!removed&&(lit<10||peak<7.9)||removed&&lit!=0)throw new AssertionError("World flood fill/removal failed: lit="+lit+" peak="+peak);
            }catch(Throwable t){error.set(t);}finally{done.incrementAndGet();}});
        });
        context.waitFor(client->done.get()==2,400);if(error.get()!=null)throw new AssertionError("World voxel test failed",error.get());
    }
    private static float[] reference() {
        float[] light=new float[16384*3];
        for(int iteration=-1;iteration<16;iteration++) {
            float[] next=new float[light.length];
            for(int z=0;z<32;z++)for(int y=0;y<16;y++)for(int x=0;x<32;x++) {
                int i=(z*512+y*32+x)*3;if(x==20)continue;
                if(x==12&&y==8&&z==16){next[i]=8;next[i+1]=2;next[i+2]=1;}
                if(x==8&&y==8&&z==16){next[i]=1;next[i+1]=2;next[i+2]=8;}
                if(iteration<0)continue;
                for(int[] d:new int[][]{{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}}) {
                    int qx=x+d[0],qy=y+d[1],qz=z+d[2];if(qx<0||qx>=32||qy<0||qy>=16||qz<0||qz>=32)continue;
                    int q=(qz*512+qy*32+qx)*3;for(int c=0;c<3;c++)next[i+c]=Math.max(next[i+c],Math.max(light[q+c]-0.5f,0));
                }
            }
            light=next;
        }
        return light;
    }
}
