package org.enyo.lumen.client.dev;

import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.enyo.lumen.client.*;
import org.enyo.lumen.client.render.*;

public final class EngineWorldSmokeTest implements FabricClientGameTest {
    public void runTest(ClientGameTestContext context) {
        if(!FabricLoader.getInstance().isDevelopmentEnvironment()||!Boolean.getBoolean("lumen.engineSmokeTest"))return;
        int[] window=context.computeOnClient(c->new int[]{c.getWindow().getScreenWidth(),c.getWindow().getScreenHeight()});
        context.runOnClient(c->{try{
            var root=c.gameDirectory.toPath().resolve("resourcepacks/Lumen-Animation-Fixture");var textures=root.resolve("assets/minecraft/textures/block");java.nio.file.Files.createDirectories(textures);
            java.nio.file.Files.writeString(root.resolve("pack.mcmeta"),"{\"pack\":{\"description\":\"Lumen animated PBR fixture\",\"min_format\":88,\"max_format\":88}}");
            for(String suffix:List.of("","_n","_s")){
                var image=new java.awt.image.BufferedImage(16,32,java.awt.image.BufferedImage.TYPE_INT_ARGB);
                for(int y=0;y<32;y++)for(int x=0;x<16;x++)image.setRGB(x,y,suffix.equals("_n")?(y<16?0xff4080ff:0xffc080ff):suffix.equals("_s")?(y<16?0xff204060:0xffc0a080):(y<16?0xff805020:0xffa06030));
                javax.imageio.ImageIO.write(image,"png",textures.resolve("oak_log"+suffix+".png").toFile());
            }
            java.nio.file.Files.writeString(textures.resolve("oak_log.png.mcmeta"),"{\"animation\":{\"interpolate\":true,\"frames\":[{\"index\":1,\"time\":3},{\"index\":0,\"time\":5}]}}");
            c.getResourcePackRepository().reload();if(!c.options.resourcePacks.contains("file/Lumen-Animation-Fixture"))c.options.resourcePacks.add("file/Lumen-Animation-Fixture");c.getResourcePackRepository().setSelected(c.options.resourcePacks);
        }catch(Exception e){throw new AssertionError(e);}});
        var initialReload=context.computeOnClient(c->c.reloadResourcePacks());context.waitFor(c->initialReload.isDone(),400);initialReload.join();context.waitFor(c->c.gui.overlay()==null,400);
        try(var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();var origin=context.computeOnClient(c->c.player.blockPosition());
            world.getServer().runOnServer(s->{var level=s.overworld();
                for(int x=-32;x<=32;x++)for(int z=-32;z<=32;z++)level.setBlock(origin.offset(x,-1,z),Blocks.QUARTZ_BLOCK.defaultBlockState(),3);
                for(int x=-2;x<=2;x++)for(int y=0;y<=3;y++)for(int z=-1;z<=4;z++)
                    level.setBlock(origin.offset(x,y,z),Blocks.AIR.defaultBlockState(),3);
                level.setBlock(origin.offset(-4,0,-4),Blocks.OAK_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.X),3);
                level.setBlock(origin.offset(-3,0,-4),Blocks.OAK_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.Y),3);
                level.setBlock(origin.offset(4,0,-4),Blocks.TORCH.defaultBlockState(),3);
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"time set noon");
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"weather rain");
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"effect give @a minecraft:night_vision 60 0 true");
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"item replace entity @a weapon.mainhand with minecraft:torch");
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"summon pig "+(origin.getX()+3)+" "+origin.getY()+" "+(origin.getZ()+3)+" {NoAI:1b}");
            });
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
            context.runOnClient(c->{c.player.setYRot(0);c.player.setXRot(35);try{LumenShaderManager.INSTANCE.select("Lumen-Engine");}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(15);var baseline=read(context);verify(baseline,true,0);
            context.runOnClient(client -> {
                var point = client.gameRenderer.mainCamera().position().add(client.player.getViewVector(1).scale(1.25));
                for (int i = 0; i < 16; i++) {
                    double offset = (i - 8) * 0.035;
                    var particle = client.particleEngine.createParticle(net.minecraft.core.particles.ParticleTypes.FLAME,
                            point.x + offset, point.y, point.z, 0, 0, 0);
                    if (particle != null) particle.setLifetime(100);
                }
            });
            context.waitTicks(3);
            try{
                int particlePixels = 0;
                for (int attempt = 0; attempt < 5 && particlePixels == 0; attempt++) {
                    particlePixels = targetCoverage(context, "particleData");
                    if (particlePixels == 0) context.waitTicks(2);
                }
                if (particlePixels == 0) throw new AssertionError("Special stage missing pixels: particleData=0, engine particles="
                        + context.computeOnClient(client -> client.particleEngine.countParticles()));
                verifyTarget(context,"weatherData",20);verifyTarget(context,"entityData",20);
            }
            catch(AssertionError stageFailure){
                // Still run the independent animation diagnostic when a transient
                // particle fixture fails; retain the original stage assertion.
                try{verifyAnimation(context);}catch(Throwable animationFailure){stageFailure.addSuppressed(animationFailure);}
                throw stageFailure;
            }
            context.runOnClient(c->{try{
                var source=c.gameDirectory.toPath().resolve("shaderpacks/Lumen-Engine");var target=c.gameDirectory.toPath().resolve("shaderpacks/Lumen-Engine-Large");
                try(var paths=java.nio.file.Files.walk(source)){for(var path:paths.toList()){var out=target.resolve(source.relativize(path));if(java.nio.file.Files.isDirectory(path))java.nio.file.Files.createDirectories(out);else java.nio.file.Files.copy(path,out,java.nio.file.StandardCopyOption.REPLACE_EXISTING);}}
                var file=target.resolve("lumen.json");var json=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();var grid=json.getAsJsonObject("materials").getAsJsonObject("worldData");
                for(String axis:List.of("width","height","depth")){grid.addProperty(axis,64);for(String image:List.of("voxel","lightA","lightB"))json.getAsJsonObject("images").getAsJsonObject(image).addProperty(axis,64);}
                for(var entry:json.getAsJsonArray("passes")){var pass=entry.getAsJsonObject();if(pass.has("phase")&&pass.get("phase").getAsString().equals("beforeWorld"))pass.add("groups",com.google.gson.JsonParser.parseString("[8,8,8]"));}
                java.nio.file.Files.writeString(file,json.toString());LumenShaderManager.INSTANCE.select("Lumen-Engine-Large");
            }catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(8);verify(read(context),true,0);
            var large=context.computeOnClient(c->LumenShaderManager.INSTANCE.activeRenderer().compute());LumenClient.LOGGER.info("Engine 64-cubed performance: resident={}, scanMs={}",large.residentBlocks(),large.blockScanNanos()/1e6);
            context.waitFor(c->LumenShaderManager.INSTANCE.activeRenderer().compute().scannedBlocks()==0,100);
            if(large.cachedSections()==0)throw new AssertionError("Large volume did not populate its section cache");
            context.runOnClient(c->{try{LumenShaderManager.INSTANCE.select("Lumen-Engine");}catch(Exception e){throw new AssertionError(e);}});context.waitTicks(5);baseline=read(context);
            verifyAnimation(context);
            if(baseline.get("environmentProbe").getFloat(16+8)<1||baseline.get("environmentProbe").getFloat(32)<1)throw new AssertionError("Held light or potion flags missing");
            var firstJitter=baseline.get("environmentProbe").getFloat(8*16);boolean advanced=false;Map<String,ByteBuffer> next=baseline;
            for(int attempt=0;attempt<8&&!advanced;attempt++){context.waitTicks(1);next=read(context);advanced=firstJitter!=next.get("environmentProbe").getFloat(8*16)||baseline.get("environmentProbe").getFloat(8*16+4)!=next.get("environmentProbe").getFloat(8*16+4);}
            if(!advanced)throw new AssertionError("Jitter sequence did not advance");
            if(next.get("environmentProbe").getFloat(4*16+12)!=1)throw new AssertionError("Depth smoothing never received center depth");
            context.runOnClient(c->c.level.setSkyFlashTime(8));context.waitTicks(1);if(read(context).get("environmentProbe").getFloat(5*16+4)!=1)throw new AssertionError("Lightning input missing");
            world.getServer().runOnServer(s->{
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"summon lightning_bolt "+origin.getX()+" "+origin.getY()+" "+(origin.getZ()+4));
                for(var bolt:s.overworld().getEntitiesOfClass(net.minecraft.world.entity.LightningBolt.class,new net.minecraft.world.phys.AABB(origin).inflate(16)))bolt.setVisualOnly(true);
            });
            world.getConnection().waitForClientboundPackets();
            context.waitFor(c->LumenShaderManager.INSTANCE.activeRenderer().geometryPipelineCount(GeometryStage.LIGHTNING)>0,100);
            if(read(context).get("environmentProbe").getFloat(6*16+12)!=1)throw new AssertionError("Lightning position missing");
            context.takeScreenshot("lumen-engine-inputs");
            var renderer=context.computeOnClient(c->LumenShaderManager.INSTANCE.activeRenderer());
            if(renderer.geometryPipelineCount(GeometryStage.PARTICLE)==0||renderer.geometryPipelineCount(GeometryStage.WEATHER)==0)throw new AssertionError("Special particle/weather pipelines did not run");
            LumenClient.LOGGER.info("Engine performance: resident={}, scanMs={}, entityPipelines={}, particlePipelines={}, weatherPipelines={}",renderer.compute().residentBlocks(),renderer.compute().blockScanNanos()/1e6,renderer.geometryPipelineCount(GeometryStage.ENTITY),renderer.geometryPipelineCount(GeometryStage.PARTICLE),renderer.geometryPipelineCount(GeometryStage.WEATHER));
            // Fabric's virtual window callback only resizes the GUI; Vulkan also
            // needs the native framebuffer notification to recreate its swapchain.
            context.runOnClient(c->{c.getWindow().setWindowed(960,540);c.framebufferSizeChanged();});context.waitFor(c->c.gameRenderer.mainRenderTarget().width!=window[0],200);context.waitTicks(5);verify(read(context),true,0);
            var reload=context.computeOnClient(c->c.reloadResourcePacks());context.waitFor(c->reload.isDone(),400);reload.join();context.waitFor(c->c.gui.overlay()==null,400);context.waitTicks(10);verify(read(context),true,0);
            world.getServer().runOnServer(s->{s.overworld().setBlock(origin.offset(4,0,-4),Blocks.AIR.defaultBlockState(),3);s.overworld().setBlock(origin.offset(-4,0,-4),Blocks.OAK_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.Y),3);});
            world.getConnection().waitForClientboundPackets();context.waitTicks(8);verify(read(context),false,0);
            world.getServer().runOnServer(s->{
                var sword=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
                sword.enchant(s.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS),1);
                s.getPlayerList().getPlayers().getFirst().setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,sword);
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"summon spider "+origin.getX()+" "+origin.getY()+" "+(origin.getZ()+5)+" {NoAI:1b}");
                for(int x=1;x<=3;x++)for(int z=4;z<=6;z++)s.overworld().setBlock(origin.offset(x,-1,z),Blocks.IRON_BLOCK.defaultBlockState(),3);
                s.overworld().setBlock(origin.offset(2,0,5),Blocks.BEACON.defaultBlockState(),3);
            });
            world.getConnection().waitForClientboundPackets();
            context.runOnClient(c->c.level.destroyBlockProgress(4242,origin.offset(0,-1,5),5));
            for(var stage:List.of(GeometryStage.GLINT,GeometryStage.EYES,GeometryStage.BEACON,GeometryStage.DAMAGED_BLOCK))context.waitFor(c->LumenShaderManager.INSTANCE.activeRenderer().geometryPipelineCount(stage)>0,200);
            verifyTarget(context,"specialData",20);context.takeScreenshot("lumen-specialized-layouts");
            context.runOnClient(c->c.level.destroyBlockProgress(4242,origin.offset(0,-1,5),-1));
            context.runOnClient(c->c.player.setXRot(0));
            AutoCloseable distantProvider=DistantGeometry.register((level,camera)->{
                var a=new DistantGeometry.Vertex(origin.getX()-3,origin.getY()+1,origin.getZ()+8,0xffff8040,42,1);
                var b=new DistantGeometry.Vertex(origin.getX()+3,origin.getY()+1,origin.getZ()+8,0xffff8040,42,1);
                var d=new DistantGeometry.Vertex(origin.getX(),origin.getY()+6,origin.getZ()+8,0xffff8040,42,1);
                double far=LumenShaderManager.INSTANCE.activeRenderer().nativeFarPlane();
                var fa=new DistantGeometry.Vertex(camera.x-far,camera.y+far/32,camera.z+far*4,0xff4080ff,43,1);
                var fb=new DistantGeometry.Vertex(camera.x+far,camera.y+far/32,camera.z+far*4,0xff4080ff,43,1);
                var fc=new DistantGeometry.Vertex(camera.x,camera.y+far*2,camera.z+far*4,0xff4080ff,43,1);
                return List.of(new DistantGeometry.Triangle(a,b,d),new DistantGeometry.Triangle(fa,fb,fc));
            });
            try{context.waitTicks(3);verifyTarget(context,"distantData",20);verifyFarDistant(context);context.takeScreenshot("lumen-distant-provider");}
            finally{try{distantProvider.close();}catch(Exception e){throw new AssertionError(e);}}
            context.runOnClient(c->c.player.setXRot(35));
            context.runOnClient(c->c.level.getChunkSource().drop(net.minecraft.world.level.ChunkPos.containing(origin.offset(-4,0,-4))));
            context.waitTicks(3);var retained=read(context);int retainedCells=0;
            for(int i=0;i<retained.get("lumen_attributes").capacity();i+=4)if((retained.get("lumen_attributes").getInt(i)&33)==32)retainedCells++;
            if(retainedCells==0)throw new AssertionError("Unloaded section data was not retained");
            var distant=context.computeOnClient(c->LumenShaderManager.INSTANCE.activeRenderer());
            if(distant.distantRetainedChunks()==0||distant.distantTriangleCount()==0)throw new AssertionError("Unloaded terrain fallback did not render");
            LumenClient.LOGGER.info("Retained unloaded geometry: cells={}, chunks={}, triangles={}",retainedCells,distant.distantRetainedChunks(),distant.distantTriangleCount());
            long uploads=context.computeOnClient(c->LumenShaderManager.INSTANCE.activeRenderer().distantVertexUploads());
            context.waitTicks(3);
            if(context.computeOnClient(c->LumenShaderManager.INSTANCE.activeRenderer().distantVertexUploads())!=uploads)throw new AssertionError("Unchanged distant geometry was uploaded again");
            world.getServer().runOnServer(s->{s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"weather clear");s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"gamemode spectator @a");s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"tp @a "+origin.getX()+" 180 "+origin.getZ()+" 0 -30");});
            context.runOnClient(c->c.options.cloudStatus().set(net.minecraft.client.CloudStatus.FANCY));
            world.getConnection().waitForClientboundPackets();context.waitTicks(8);
            context.waitFor(c->LumenShaderManager.INSTANCE.activeRenderer().geometryPipelineCount(GeometryStage.CLOUD)>0,200);
            verifyTarget(context,"cloudData",20);
            context.takeScreenshot("lumen-engine-clouds");
            for(String dimension:List.of("minecraft:the_nether","minecraft:the_end","minecraft:overworld")) {
                world.getServer().runOnServer(s->s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"execute as @a in "+dimension+" run tp @s 0 80 0"));
                context.waitFor(c->c.level!=null&&c.level.dimension().identifier().toString().equals(dimension),400);world.getConnection().waitForChunksRender();context.waitTicks(8);
                int expected=dimension.equals("minecraft:the_nether")?-1:dimension.equals("minecraft:the_end")?1:0;
                if(read(context).get("environmentProbe").getFloat(7*16)!=expected)throw new AssertionError("Dimension uniform did not reset");
            }
            context.runOnClient(c->{try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
            if(org.enyo.lumen.client.render.WorldGeometryChanges.tracking())throw new AssertionError("World cache tracking remains active with shaders Off");
        }finally{context.runOnClient(c->{c.getWindow().setWindowed(window[0],window[1]);c.framebufferSizeChanged();c.options.resourcePacks.remove("file/Lumen-Animation-Fixture");});}
            LumenClient.LOGGER.info("LUMEN_ENGINE_SMOKE: PASS (32/64-cubed cached off-camera voxelization, retained unloaded cells/terrain, distant provider meshes, blockstate IDs, baked surface matching, animated PBR mip uploads, dirty seed/flood fill, environment inputs, particles/clouds/weather, glint/eyes/beacon/crumbling/lightning stages, jitter, reload, dimensions and physical window resize)");
    }
    private static void verifyAnimation(ClientGameTestContext context){
        var animationFrames=new HashSet<PbrAnimationClock.Frame>();
        for(int sample=0;sample<12;sample++){
            var done=new AtomicBoolean();var failure=new AtomicReference<Throwable>();
            context.runOnClient(c->LumenShaderManager.INSTANCE.activeRenderer().materials().readAnimatedSample(net.minecraft.resources.Identifier.withDefaultNamespace("block/oak_log"),(frame,error)->{animationFrames.add(frame);failure.set(error);done.set(true);}));
            context.waitFor(c->done.get(),400);if(failure.get()!=null)throw new AssertionError(failure.get());context.waitTicks(1);
        }
        if(animationFrames.size()<2||animationFrames.stream().noneMatch(f->f.fraction()>0))throw new AssertionError("Native companion animation/interpolation did not advance: "+animationFrames);
        LumenClient.LOGGER.info("LUMEN_ANIMATED_PBR: PASS (discrete frames, interpolation and every uploaded mip)");
    }
    private static Map<String,ByteBuffer> read(ClientGameTestContext context) {
        var data=new HashMap<String,ByteBuffer>();var done=new AtomicInteger();
        context.runOnClient(c->{var renderer=LumenShaderManager.INSTANCE.activeRenderer();if(renderer==null)throw new AssertionError(LumenShaderManager.INSTANCE.status());
            for(String name:List.of("lumen_materials","lumen_attributes","lumen_quads","lumen_quad_data","lightA","environmentProbe"))renderer.compute().readImage(name,b->{var copy=ByteBuffer.allocate(b.remaining()).order(ByteOrder.nativeOrder());copy.put(b).flip();data.put(name,copy);done.incrementAndGet();});
            var texture=renderer.targetTexture("stateData");int size=texture.getWidth(0)*texture.getHeight(0)*16;
            var buffer=com.mojang.blaze3d.systems.RenderSystem.getDevice().createBuffer(()->"Baked tangent terrain probe",com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.blaze3d.buffers.GpuBuffer.USAGE_MAP_READ,size);
            com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,buffer,0,()->{try(var mapped=buffer.map(true,false)){var copy=ByteBuffer.allocate(size).order(ByteOrder.nativeOrder());copy.put(mapped.data()).flip();data.put("stateData",copy);}finally{buffer.close();done.incrementAndGet();}},0);
        });context.waitFor(c->done.get()==7,400);return data;
    }
    private static void verifyTarget(ClientGameTestContext context,String name,int minimum) {
        int pixels = targetCoverage(context, name);
        if(pixels<minimum)throw new AssertionError("Special stage missing pixels: "+name+"="+pixels);
    }
    private static int targetCoverage(ClientGameTestContext context,String name) {
        var done=new AtomicBoolean();var pixels=new AtomicInteger();
        context.runOnClient(c->{var texture=LumenShaderManager.INSTANCE.activeRenderer().targetTexture(name);int size=texture.getWidth(0)*texture.getHeight(0)*16;
            var device=com.mojang.blaze3d.systems.RenderSystem.getDevice();var buffer=device.createBuffer(()->"Special rendering coverage",com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.blaze3d.buffers.GpuBuffer.USAGE_MAP_READ,size);
            device.createCommandEncoder().copyTextureToBuffer(texture,buffer,0,()->{try(var mapped=buffer.map(true,false)){var bytes=mapped.data().order(ByteOrder.nativeOrder());for(int i=0;i<size;i+=16)if(bytes.getFloat(i+12)>0.5)pixels.incrementAndGet();}finally{buffer.close();done.set(true);}},0);
        });context.waitFor(c->done.get(),400);return pixels.get();
    }
    private static void verifyFarDistant(ClientGameTestContext context){
        var done=new AtomicBoolean();var pixels=new AtomicInteger();
        context.runOnClient(c->{var renderer=LumenShaderManager.INSTANCE.activeRenderer();var texture=renderer.targetTexture("distantData");int size=texture.getWidth(0)*texture.getHeight(0)*16;float far=renderer.nativeFarPlane();
            var device=com.mojang.blaze3d.systems.RenderSystem.getDevice();var buffer=device.createBuffer(()->"Far distant coverage",com.mojang.blaze3d.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.blaze3d.buffers.GpuBuffer.USAGE_MAP_READ,size);
            device.createCommandEncoder().copyTextureToBuffer(texture,buffer,0,()->{try(var mapped=buffer.map(true,false)){var data=mapped.data().order(ByteOrder.nativeOrder());for(int i=0;i<size;i+=16)if(data.getFloat(i)==43&&data.getFloat(i+8)>far)pixels.incrementAndGet();}finally{buffer.close();done.set(true);}},0);
        });context.waitFor(c->done.get(),400);if(pixels.get()<20)throw new AssertionError("Geometry beyond the native far plane did not render: "+pixels.get());
        LumenClient.LOGGER.info("Distant geometry beyond native far plane: {} pixels",pixels.get());
    }
    private static void verify(Map<String,ByteBuffer> data,boolean emitter,int dimension) {
        int xLogs=0,yLogs=0,torch=0,baked=0,emitting=0;var materials=data.get("lumen_materials");var ranges=data.get("lumen_quads");var light=data.get("lightA");
        for(int i=0;i<materials.capacity()/4;i++) {int id=materials.getInt(i*4);if(id==501)xLogs++;if(id==502)yLogs++;if(id==701)torch++;if((ranges.getInt(i*4)>>>24)>0)baked++;if(Float.float16ToFloat(light.getShort(i*8))>0.1)emitting++;}
        if(emitter?(xLogs!=1||yLogs!=1||torch!=1||emitting<7):(xLogs!=0||yLogs!=2||torch!=0||emitting!=0))throw new AssertionError("Off-camera state/voxel mismatch: "+xLogs+"/"+yLogs+"/"+torch+"/"+emitting);
        if(baked<10)throw new AssertionError("Baked model ranges absent");
        int matched=0;var terrain=data.get("stateData");for(int i=0;i<terrain.capacity();i+=16)if(terrain.getFloat(i+8)>0.5)matched++;
        if(matched<100)throw new AssertionError("Baked tangent/model surface matching absent: "+matched);
        if(data.get("environmentProbe").getFloat(7*16)!=dimension)throw new AssertionError("Environment dimension mismatch");
    }
}
