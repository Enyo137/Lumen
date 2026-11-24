package org.enyo.lumen.client.dev;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import org.enyo.lumen.client.*;
/** Readback proves independent caster selection, custom programs, colored maps and shadow graph ordering. */
public final class AdvancedShadowSmokeTest implements FabricClientGameTest {
    public void runTest(ClientGameTestContext context) {
        if(!FabricLoader.getInstance().isDevelopmentEnvironment()||!Boolean.getBoolean("lumen.shadowSmokeTest"))return;
        try(var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();var origin=context.computeOnClient(c->c.player.blockPosition());
            world.getServer().runOnServer(server->{
                var level=server.overworld();
                for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++)level.setBlock(origin.offset(x,-1,z),Blocks.QUARTZ_BLOCK.defaultBlockState(),3);
                for(int x=-3;x<=3;x++)if(x!=0)for(int z=1;z<=3;z++)level.setBlock(origin.offset(x,4,z),(x<0?Blocks.STAINED_GLASS.red():Blocks.STAINED_GLASS.blue()).defaultBlockState(),3);
                level.setBlock(origin.offset(2,2,2),Blocks.STONE.defaultBlockState(),3);
                level.setBlock(origin.offset(5,0,-4),Blocks.CHEST.defaultBlockState(),3);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"summon pig "+(origin.getX()-5)+" "+origin.getY()+" "+(origin.getZ()-4)+" {NoAI:1b,Silent:1b,Invulnerable:1b}");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
            });
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
            context.runOnClient(c->{c.player.setYRot(0);c.player.setXRot(55);try{LumenShaderManager.INSTANCE.select("Lumen-Shadow-Advanced");LumenShaderManager.INSTANCE.profile("NORMAL");}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(15);var baseline=verify(context,true,true,true);context.takeScreenshot("lumen-advanced-shadow-color");
            context.runOnClient(c->{try{LumenShaderManager.INSTANCE.profile("DISPLACED");}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(6);var displaced=verify(context,true,true,true);
            if(Math.abs(displaced.meanY-baseline.meanY-2)>0.1)throw new AssertionError("Custom shadow vertex deformation did not move casters: "+baseline.meanY+"/"+displaced.meanY);
            context.runOnClient(c->{try{LumenShaderManager.INSTANCE.profile("NORMAL");}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(6);baseline=verify(context,true,true,true);
            world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"tp @e[type=pig] "+(origin.getX()-2)+" "+origin.getY()+" "+(origin.getZ()-4)));
            world.getConnection().waitForClientboundPackets();context.waitTicks(8);var moved=verify(context,true,true,true);
            if(Math.abs(moved.entityX-baseline.entityX)<5)throw new AssertionError("Moving off-camera entity did not move its shadow: "+baseline.entityX+" -> "+moved.entityX);
            var reload=context.computeOnClient(c->c.reloadResourcePacks());context.waitFor(c->reload.isDone(),400);reload.join();context.waitFor(c->c.gui.overlay()==null,400);
            context.waitTicks(8);verify(context,true,true,true);
            context.runOnClient(c->{try{LumenShaderManager.INSTANCE.reload();}catch(Exception e){throw new AssertionError(e);}});context.waitTicks(6);verify(context,true,true,true);
            world.getServer().runOnServer(server->{
                for(int x=-3;x<=3;x++)if(x!=0)for(int z=1;z<=3;z++)server.overworld().setBlock(origin.offset(x,4,z),Blocks.AIR.defaultBlockState(),3);
                server.overworld().setBlock(origin.offset(5,0,-4),Blocks.AIR.defaultBlockState(),3);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"kill @e[type=pig]");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"kill @e[type=experience_orb]");
                // Remove drops as well; items have legitimate entity caster stages.
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"kill @e[type=item]");
            });
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();context.waitTicks(30);verify(context,false,false,false);
            world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set midnight"));
            world.getConnection().waitForClientboundPackets();context.waitTicks(10);verify(context,false,false,false);
            if(!context.computeOnClient(c->LumenShaderManager.INSTANCE.activeRenderer().shadows().camera.moon))throw new AssertionError("Moon light was not selected");
            context.runOnClient(c->{try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
        }
        LumenClient.LOGGER.info("LUMEN_ADVANCED_SHADOW_SMOKE: PASS (colored glass, opaque/translucent depth, off-camera animated entity/chest casters, custom deformation, vertex/fragment storage writes consumed by shadow compute, depth/color mipmaps, hardware comparisons, shadow composites/compute, movement, reload, removal, moon and Off)");
    }
    private record Metrics(float meanY,float entityX){}
    private static Metrics verify(ClientGameTestContext context,boolean glass,boolean entity,boolean blockEntity) {
        var images=read(context);var meta=images.get("meta");var color=images.get("color");var depth=images.get("depth");var opaque=images.get("opaque");var proof=images.get("proof");
        int red=0,blue=0,entities=0,blocks=0,occupied=0,translucent=0;double ys=0,xs=0;
        int width=(int)Math.sqrt(depth.capacity()/4);
        for(int i=0;i<depth.capacity()/4;i++) {
            float d=depth.getFloat(i*4),o=opaque.getFloat(i*4);if(!Float.isFinite(d)||d<0||d>1||d>o+1e-6)throw new AssertionError("Invalid dual shadow depth");
            if(d+1e-5<o)translucent++;
            int stage=(int)meta.getFloat(i*16),id=(int)meta.getFloat(i*16+4);
            if(stage>0){occupied++;ys+=meta.getFloat(i*16+8);}
            if(stage==2){entities++;xs+=i%width;}if(stage==3)blocks++;
            if(id==201){red++;if(half(color,i*8)<=half(color,i*8+2)+0.05)throw new AssertionError("Red glass lost its shadow tint");}
            if(id==202){blue++;if(half(color,i*8+4)<=half(color,i*8)+0.05)throw new AssertionError("Blue glass lost its shadow tint");}
            if(Math.abs(proof.getFloat(i*16)-1)>0.001||Math.abs(proof.getFloat(i*16+4))>0.001)throw new AssertionError("Hardware comparison sampler failed at "+i+": "+proof.getFloat(i*16)+"/"+proof.getFloat(i*16+4));
        }
        LumenClient.LOGGER.info("Advanced initial maps: red={},blue={},entities={},blocks={},occupied={},translucent={},stats={}/{}",red,blue,entities,blocks,occupied,translucent,images.get("statistics").getFloat(0),images.get("statistics").getFloat(4));
        if(glass&&(red<20||blue<20||translucent<20)||!glass&&(red!=0||blue!=0))throw new AssertionError("Colored shadow coverage mismatch: "+red+"/"+blue+"/"+translucent);
        if(entity?entities<20:entities!=0)throw new AssertionError("Entity caster coverage mismatch: "+entities);
        if(blockEntity?blocks<20:blocks!=0)throw new AssertionError("Block entity caster coverage mismatch: "+blocks);
        var mip=images.get("mip");for(int y=0;y<width/2;y++)for(int x=0;x<width/2;x++) {
            int base=y*2*width+x*2;float expected=(depth.getFloat(base*4)+depth.getFloat((base+1)*4)+depth.getFloat((base+width)*4)+depth.getFloat((base+width+1)*4))*0.25f;
            if(Math.abs(mip.getFloat((y*width/2+x)*4)-expected)>1e-6)throw new AssertionError("Depth mip reduction mismatch");
        }
        var stats=images.get("statistics");if(stats.getFloat(0)<100||stats.getFloat(4)!=1)throw new AssertionError("Shadow compute did not see caster writes/active light: "+stats.getFloat(0)+"/"+stats.getFloat(4));
        if(stats.getFloat(12)<100)throw new AssertionError("Shadow compute did not see vertex-stage storage writes: "+stats.getFloat(12));
        LumenClient.LOGGER.info("Advanced shadow GPU: red={}, blue={}, entity={}, blockEntity={}, translucent={}, caster fragments={}",red,blue,entities,blocks,translucent,stats.getFloat(0));
        return new Metrics((float)(ys/Math.max(1,occupied)),(float)(xs/Math.max(1,entities)));
    }
    private static Map<String,ByteBuffer> read(ClientGameTestContext context) {
        var result=new HashMap<String,ByteBuffer>();var done=new AtomicInteger();var error=new AtomicReference<Throwable>();
        context.runOnClient(c->{var renderer=LumenShaderManager.INSTANCE.activeRenderer();if(renderer==null)throw new AssertionError("Advanced shadows disabled: "+LumenShaderManager.INSTANCE.status());
            var shadow=renderer.shadows();LumenClient.LOGGER.info("Advanced casters: active={},sections={},entities={},blocks={},light={},camera={}",shadow.camera.valid,shadow.casterSections,shadow.casterEntities,shadow.casterBlockEntities,shadow.camera.direction,shadow.context.camera());var textures=Map.of("depth",shadow.depthTexture(),"opaque",shadow.opaqueDepthTexture(),"color",shadow.colorTexture(0),"meta",shadow.colorTexture(1),"proof",renderer.targetTexture("samplerProof"),"mip",shadow.depthTexture());
            textures.forEach((name,texture)->{int mip=name.equals("mip")?1:0,size=texture.getWidth(mip)*texture.getHeight(mip)*texture.getFormat().blockSize();
                var buffer=RenderSystem.getDevice().createBuffer(()->"Advanced shadow readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,size);
                RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,buffer,0,()->{try(var mapped=buffer.map(true,false)){var copy=ByteBuffer.allocate(size).order(ByteOrder.nativeOrder());copy.put(mapped.data()).flip();result.put(name,copy);}catch(Throwable t){error.set(t);}finally{buffer.close();done.incrementAndGet();}},mip);
            });
            renderer.compute().readImage("statistics",bytes->{var copy=ByteBuffer.allocate(bytes.remaining()).order(ByteOrder.nativeOrder());copy.put(bytes).flip();result.put("statistics",copy);done.incrementAndGet();});
        });
        context.waitFor(c->done.get()==7,400);if(error.get()!=null)throw new AssertionError(error.get());return result;
    }
    private static float half(ByteBuffer b,int offset){return Float.float16ToFloat(b.getShort(offset));}
}
