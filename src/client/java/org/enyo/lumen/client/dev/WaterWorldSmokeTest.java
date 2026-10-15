package org.enyo.lumen.client.dev;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import org.enyo.lumen.client.*;

/** Actual water/glass draws, multiplicative transmission and independent front-surface depth. */
public final class WaterWorldSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if(!FabricLoader.getInstance().isDevelopmentEnvironment()||!Boolean.getBoolean("lumen.waterSmokeTest"))return;
        var blends=new AtomicInteger();var blendError=new AtomicReference<Throwable>();
        context.runOnClient(client->org.enyo.lumen.client.render.TranslucentBlendProbe.verify(error->{if(error!=null)blendError.set(error);blends.incrementAndGet();}));
        context.waitFor(client->blends.get()==2,400);if(blendError.get()!=null)throw new AssertionError(blendError.get());
        try(var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var origin=context.computeOnClient(client->client.player.blockPosition());
            world.getServer().runOnServer(server->{
                var level=server.overworld();
                for(int x=-4;x<=4;x++)for(int z=1;z<=10;z++) {
                    level.setBlock(origin.offset(x,-2,z),Blocks.QUARTZ_BLOCK.defaultBlockState(),3);
                    level.setBlock(origin.offset(x,-1,z),(Math.abs(x)==4||z==1||z==10?Blocks.QUARTZ_BLOCK:Blocks.WATER).defaultBlockState(),3);
                }
                for(int x=-2;x<=0;x++)for(int y=0;y<=2;y++)level.setBlock(origin.offset(x,y,5),Blocks.STAINED_GLASS.red().defaultBlockState(),3);
                for(int x=-1;x<=2;x++)for(int y=0;y<=2;y++)level.setBlock(origin.offset(x,y,7),Blocks.STAINED_GLASS.blue().defaultBlockState(),3);
                level.setBlock(origin.offset(1,-1,4),Blocks.KELP.defaultBlockState(),3);
                level.setBlock(origin.offset(2,0,3),Blocks.QUARTZ_BLOCK.defaultBlockState(),3);
                // Complete the frame first: neighbor updates remove unsupported portal blocks.
                for(int x=3;x<=6;x++)for(int y=0;y<=4;y++)if(x==3||x==6||y==0||y==4)
                    level.setBlock(origin.offset(x,y,8),Blocks.OBSIDIAN.defaultBlockState(),3);
                for(int x=4;x<=5;x++)for(int y=1;y<=3;y++)level.setBlock(origin.offset(x,y,8),Blocks.NETHER_PORTAL.defaultBlockState(),2);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
            });
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
            context.runOnClient(client->{
                var kelp=origin.offset(1,-1,4);var water=origin.offset(2,-1,4);
                var a=org.enyo.lumen.client.render.DistantSurface.sample(client.level,client.level.getChunkAt(kelp),kelp.getX(),kelp.getZ());
                var b=org.enyo.lumen.client.render.DistantSurface.sample(client.level,client.level.getChunkAt(water),water.getX(),water.getZ());
                if(a==null||b==null||!a.state().is(Blocks.WATER)||Math.abs(a.height()-b.height())>1e-6)throw new AssertionError("Distant kelp column protrudes above water: "+a+" / "+b);
            });
            context.runOnClient(client->{try {
                client.player.setYRot(0);client.player.setXRot(22);
                LumenShaderManager.INSTANCE.select("Lumen-Water");
                LumenShaderManager.INSTANCE.profile("DIAGNOSTIC");
            }catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(20);verify(context,false,false);context.takeScreenshot("lumen-water-diagnostic");
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.profile("WATER");}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(8);verify(context,false,true);context.takeScreenshot("lumen-water-optics");
            var waveStart=read(context);context.waitTicks(12);var waveEnd=read(context);int displaced=0;
            for(int i=0;i<waveStart.get("surfaceData").capacity();i+=16)if((int)waveStart.get("surfaceData").getFloat(i)==100&&(int)waveEnd.get("surfaceData").getFloat(i)==100&&Math.abs(waveStart.get("surfacePosition").getFloat(i+4)-waveEnd.get("surfacePosition").getFloat(i+4))>0.001)displaced++;
            if(displaced<20)throw new AssertionError("Water vertex displacement did not animate GPU positions: "+displaced);
            verifyHand(context);
            context.runOnClient(client->client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD)));
            context.waitTicks(10);verifyHand(context);context.takeScreenshot("lumen-water-held-sword");
            context.runOnClient(client->{
                client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CHEST));
                client.player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD));
            });
            context.waitTicks(10);verifyHand(context);context.takeScreenshot("lumen-water-both-hands");
            context.runOnClient(client->client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(Blocks.STAINED_GLASS.blue().asItem())));
            context.waitTicks(10);verifyHand(context);context.takeScreenshot("lumen-water-held-glass");
            context.runOnClient(client->{client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.ItemStack.EMPTY);client.player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,net.minecraft.world.item.ItemStack.EMPTY);});
            context.waitTicks(10);verifyPortalAnimation(context);
            var reload=context.computeOnClient(client->client.reloadResourcePacks());
            context.waitFor(client->reload.isDone(),400);reload.join();context.waitFor(client->client.gui.overlay()==null,400);
            context.waitTicks(10);verify(context,false,true);
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.reload();}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(8);verify(context,false,true);
            context.runOnClient(client->client.gameRenderer.mainRenderTarget().resize(640,360));
            context.waitTicks(6);verify(context,false,true);
            context.runOnClient(client->client.gameRenderer.mainRenderTarget().resize(client.getWindow().getWidth(),client.getWindow().getHeight()));
            world.getServer().runOnServer(server->{
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"gamemode spectator @a");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"tp @a "+(origin.getX()+0.5)+" "+(origin.getY()-2.3)+" "+(origin.getZ()+3.5)+" 0 0");
            });
            world.getConnection().waitForClientboundPackets();context.waitTicks(10);verify(context,true,true);context.takeScreenshot("lumen-water-underwater");
            world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"tp @a "+(origin.getX()+0.5)+" "+origin.getY()+" "+(origin.getZ()+0.5)+" 0 -80"));
            world.getConnection().waitForClientboundPackets();context.waitTicks(8);verifyEmpty(context);
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
        }
        LumenClient.LOGGER.info("LUMEN_WATER_SMOKE: PASS (water/glass IDs, vertex displacement, weighted transparency, four peeled depth layers, nearest depth/normal, opaque occlusion, optics/underwater, reload, resize, empty clearing and Off)");
    }
    private static Map<String,ByteBuffer> read(ClientGameTestContext context) {
        var completed=new AtomicInteger();var error=new AtomicReference<Throwable>();var result=new HashMap<String,ByteBuffer>();
        var names=List.of("accumulation","revealage","layers","surfacePosition","surfaceNormal","surfaceData","opaqueMaterial","nearestDepth","opaqueDepth","final","handReference","handDepthProof","surfaceData1","surfaceData2","surfaceData3","depth1","depth2","depth3");
        context.runOnClient(client->{
            var renderer=LumenShaderManager.INSTANCE.activeRenderer();
            if(renderer==null)throw new AssertionError("Water disabled: "+LumenShaderManager.INSTANCE.status());
            for(String name:names) {
                GpuTexture texture=name.equals("nearestDepth")?renderer.translucentDepthTexture():name.equals("opaqueDepth")?renderer.snapshotTexture("OpaqueDepth"):name.matches("depth[1-3]")?renderer.translucentDepthTexture(Integer.parseInt(name.substring(5))):name.matches("surfaceData[1-3]")?renderer.targetTexture("_lumen_layer_"+name.substring(11)+"_surfaceData"):renderer.targetTexture(name);
                int size=texture.getWidth(0)*texture.getHeight(0)*texture.getFormat().blockSize();
                var buffer=RenderSystem.getDevice().createBuffer(()->"Water readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,size);
                RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,buffer,0,()->{
                    try(var mapped=buffer.map(true,false)) {
                        var copy=ByteBuffer.allocate(size).order(ByteOrder.nativeOrder());copy.put(mapped.data()).flip();result.put(name,copy);
                    }catch(Throwable t){error.set(t);}finally{buffer.close();completed.incrementAndGet();}
                },0);
            }
        });
        context.waitFor(client->completed.get()==names.size(),400);if(error.get()!=null)throw new AssertionError(error.get());return result;
    }
    private static void verify(ClientGameTestContext context,boolean underwater,boolean optics) {
        var images=read(context);var data=images.get("surfaceData");var position=images.get("surfacePosition");var normal=images.get("surfaceNormal");
        var layers=images.get("layers");var accum=images.get("accumulation");var reveal=images.get("revealage");
        var depth=images.get("nearestDepth");var opaque=images.get("opaqueDepth");var material=images.get("opaqueMaterial");
        Map<Integer,Integer> ids=new HashMap<>();int overlap=0,thick=0,under=0,peeled=0;
        for(int i=0;i<data.capacity()/16;i++) {
            float count=layers.getFloat(i*16+4),alpha=half(reveal,i*8),sum=layers.getFloat(i*16);
            if(!Float.isFinite(alpha)||alpha<0||alpha>1.001||Math.abs(alpha-Math.exp(sum))>0.015)throw new AssertionError("Revealage blend mismatch");
            if(count>1.5)overlap++;
            float previous=depth.getFloat(i*4),opaqueZ=opaque.getFloat(i*4);
            boolean missing=data.getFloat(i*16+12)<=0;
            for(int layer=1;layer<4;layer++){
                float present=images.get("surfaceData"+layer).getFloat(i*16+12),layerDepth=images.get("depth"+layer).getFloat(i*4);
                if(present>0){
                    if(missing||layerDepth>=previous-0.0000001f||layerDepth+1e-6<opaqueZ||Math.abs(present-layerDepth)>1e-6)throw new AssertionError("Depth peeling ordering/occlusion mismatch in layer "+layer);
                    peeled++;previous=layerDepth;
                }else{missing=true;if(Math.abs(layerDepth-opaqueZ)>1e-6)throw new AssertionError("Empty peeled layer lost opaque depth");}
            }
            if(layers.getFloat(i*16+12)>0.1)thick++;
            if(count>0&&half(accum,i*8+6)<=0)throw new AssertionError("Missing weighted alpha");
            if(material.getFloat(i*16+12)>0.5&&Set.of(100,201,202).contains((int)material.getFloat(i*16)))throw new AssertionError("Translucency overwrote opaque material IDs");
            float z=data.getFloat(i*16+12),nearest=depth.getFloat(i*4),behind=opaque.getFloat(i*4);
            if(z<=0) {
                if(Math.abs(nearest-behind)>1e-6)throw new AssertionError("Empty nearest-surface depth did not preserve opaque depth");
                continue;
            }
            int id=(int)data.getFloat(i*16);ids.merge(id,1,Integer::sum);
            if(!Set.of(0,100,201,202,300).contains(id))throw new AssertionError("Unknown translucent material ID: "+id);
            if(Math.abs(z-nearest)>1e-6||z+1e-6<behind||Math.abs(data.getFloat(i*16+8)-behind)>1e-6)throw new AssertionError("Nearest surface/depth/opaque occlusion mismatch");
            float x=half(normal,i*8),y=half(normal,i*8+2),n=half(normal,i*8+4);
            if(Math.abs(x*x+y*y+n*n-1)>0.02)throw new AssertionError("Invalid nearest surface normal");
            if(position.getFloat(i*16+12)>1.5)under++;
        }
        LumenClient.LOGGER.info("Water GPU: IDs={}, overlap={}, thickness={}, underwater={}",ids,overlap,thick,under);
        if(ids.getOrDefault(100,0)<20||(!underwater&&(ids.getOrDefault(201,0)<20||ids.getOrDefault(202,0)<20||overlap<20)))throw new AssertionError("Missing water/glass/multiple layers");
        if(optics&&thick<20)throw new AssertionError("Opaque depth thickness was not available");
        if(underwater&&under<20)throw new AssertionError("Missing camera-fluid ABI");
        if(!underwater&&peeled<20)throw new AssertionError("Additional refractive depth layers absent");
    }
    private static void verifyEmpty(ClientGameTestContext context) {
        var images=read(context);
        for(int i=0;i<images.get("layers").capacity()/16;i++) {
            if(images.get("layers").getFloat(i*16+4)!=0||images.get("surfaceData").getFloat(i*16+12)!=0||half(images.get("revealage"),i*8)!=1)throw new AssertionError("Stale translucent data after camera turn");
        }
    }
    private static float half(ByteBuffer data,int offset) {return Float.float16ToFloat(data.getShort(offset));}
    private static void verifyHand(ClientGameTestContext context) {
        var images=read(context);var mask=images.get("handDepthProof");var reference=images.get("handReference");var result=images.get("final");
        int pixels=0,overWater=0;
        for(int i=0;i<mask.capacity()/4;i++)if(mask.getFloat(i*4)>0) {
            pixels++;if(half(images.get("revealage"),i*8)<0.99)overWater++;
            for(int c=0;c<4;c++)if(Math.abs(Byte.toUnsignedInt(result.get(i*4+c))-Byte.toUnsignedInt(reference.get(i*4+c)))>1)
                throw new AssertionError("Water altered a foreground hand/item pixel");
        }
        if(pixels<100||overWater<20)throw new AssertionError("Hand test lacks foreground overlap: "+pixels+"/"+overWater);
        LumenClient.LOGGER.info("Water hand priority: pixels={}, over translucent terrain={}",pixels,overWater);
    }
    private static void verifyPortalAnimation(ClientGameTestContext context) {
        var first=read(context);context.waitTicks(6);var second=read(context);int purple=0,animated=0;
        for(int i=0;i<first.get("surfaceData").capacity()/16;i++)if(first.get("surfaceData").getFloat(i*16)==300&&second.get("surfaceData").getFloat(i*16)==300) {
            float r=half(first.get("accumulation"),i*8),g=half(first.get("accumulation"),i*8+2),b=half(first.get("accumulation"),i*8+4);
            if(r>g*1.3&&b>g*1.3)purple++;
            if(Math.abs(r-half(second.get("accumulation"),i*8))>0.001||Math.abs(b-half(second.get("accumulation"),i*8+4))>0.001)animated++;
        }
        if(purple<20||animated<20)throw new AssertionError("Portal lost its purple/animated texture: "+purple+"/"+animated);
        LumenClient.LOGGER.info("Water portal preservation: purple={}, animated={}",purple,animated);
        context.takeScreenshot("lumen-water-portal");
    }
}
