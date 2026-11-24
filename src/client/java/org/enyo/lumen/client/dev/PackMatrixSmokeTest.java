package org.enyo.lumen.client.dev;

import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.*;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.level.block.Blocks;
import org.enyo.lumen.client.*;

/** Actual archives, live world submissions and GPU readback; appearance still needs review. */
public final class PackMatrixSmokeTest implements FabricClientGameTest {
    public void runTest(ClientGameTestContext context){
        if(!Boolean.getBoolean("lumen.packMatrixSmokeTest"))return;
        boolean reference=Boolean.getBoolean("lumen.packMatrixIrisReference");
        var options=new LinkedHashMap<String,String>();
        for(String option:System.getProperty("lumen.packMatrixOptions","").split(","))if(!option.isBlank()){
            String[] parts=option.split("=",2);if(parts.length!=2)throw new IllegalArgumentException("Matrix options require name=value");options.put(parts[0].strip(),parts[1].strip());
        }
        if(reference&&!options.isEmpty())throw new IllegalArgumentException("Matrix option overrides currently require the Lumen backend");
        int settleTicks=Integer.getInteger("lumen.packMatrixSettleTicks",8);
        if(settleTicks<8||settleTicks>1200)throw new IllegalArgumentException("Matrix settling must be 8..1200 ticks");
        context.runOnClient(client->{if(reference?org.enyo.lumen.client.render.VulkanPackRenderer.isVulkan():!org.enyo.lumen.client.render.VulkanPackRenderer.isVulkan())throw new AssertionError("Pack matrix requires "+(reference?"the OpenGL Iris reference":"the Vulkan backend"));});
        Path source=Path.of(System.getProperty("lumen.packMatrixDirectory","C:/Users/codaf/AppData/Roaming/ModrinthApp/profiles/1.21.8/shaderpacks"));
        var results=new ArrayList<String>();var hashes=new LinkedHashMap<Path,byte[]>();
        Path output=Path.of(System.getProperty("lumen.packMatrixReport",context.computeOnClient(client->client.gameDirectory.toPath().getParent().resolve(".work/pack-runtime-matrix.txt")).toString()));
        try{
            Path target=context.computeOnClient(client->client.gameDirectory.toPath().resolve("shaderpacks"));Files.createDirectories(target);
            List<Path> packs;try(var files=Files.list(source)){packs=files.filter(p->p.getFileName().toString().endsWith(".zip")).sorted().toList();}
            if(packs.isEmpty())throw new IllegalArgumentException("No shaderpack archives in "+source);
            var first=Arrays.stream(System.getProperty("lumen.packMatrixFirst","").split(",")).map(String::strip).filter(s->!s.isEmpty()).map(s->s.toLowerCase(Locale.ROOT)).toList();
            if(!first.isEmpty())packs=packs.stream().sorted(Comparator.comparingInt((Path p)->first.stream().anyMatch(prefix->p.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(prefix))?0:1).thenComparing(Comparator.naturalOrder())).toList();
            for(Path pack:packs){hashes.put(pack,MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(pack)));Files.copy(pack,target.resolve(pack.getFileName()),StandardCopyOption.REPLACE_EXISTING);}
            String firstPack=packs.getFirst().getFileName().toString();
            if(Boolean.getBoolean("lumen.packMatrixColdJoin"))context.runOnClient(client->{try{LumenShaderManager.INSTANCE.stageSelection(firstPack);if(LumenShaderManager.INSTANCE.activeRenderer()!=null)throw new AssertionError("Menu compiled the cold-join pack");}catch(Exception e){throw new AssertionError(e);}});
            try(var world=context.worldBuilder().create()){
                if(Boolean.getBoolean("lumen.packMatrixColdJoin")){
                    context.waitFor(client->{var renderer=LumenShaderManager.INSTANCE.activeRenderer();return renderer!=null&&renderer.preparationComplete();},2400);
                    verify(context,packs.getFirst().getFileName().toString());context.takeScreenshot("lumen-pack-cold-join");
                    LumenClient.LOGGER.info("LUMEN_PACK_COLD_JOIN: PASS (pack selected before world/chunk arrival; finite first prepared image)");
                }
                world.getConnection().waitForChunksRender();
                int altitude=Integer.getInteger("lumen.packMatrixAltitude",-60);
                if(altitude<-60||altitude>300)throw new IllegalArgumentException("Matrix altitude must be -60..300");
                var origin=context.computeOnClient(client->client.player.blockPosition().atY(altitude));
                world.getServer().runOnServer(server->{var level=server.overworld();
                    for(int x=-6;x<=6;x++)for(int z=-3;z<=10;z++)level.setBlock(origin.offset(x,-1,z),Blocks.STONE.defaultBlockState(),3);
                    level.setBlock(origin.offset(-3,0,4),Blocks.GLOWSTONE.defaultBlockState(),3);level.setBlock(origin.offset(3,0,4),Blocks.CHEST.defaultBlockState(),3);
                    level.setBlock(origin.offset(-4,0,2),Blocks.OAK_LEAVES.defaultBlockState(),3);level.setBlock(origin.offset(-4,0,3),Blocks.BIRCH_LEAVES.defaultBlockState(),3);
                    for(int x=-2;x<=2;x++)for(int z=2;z<=6;z++)level.setBlock(origin.offset(x,-1,z),Blocks.WATER.defaultBlockState(),3);
                    level.setBlock(origin.offset(0,-1,4),Blocks.KELP.defaultBlockState(),3);level.setBlock(origin.offset(4,0,4),Blocks.SHORT_GRASS.defaultBlockState(),3);
                    var commands=server.getCommands();var commandSource=server.createCommandSourceStack();commands.performPrefixedCommand(commandSource,"time set "+System.getProperty("lumen.packMatrixTime","noon"));commands.performPrefixedCommand(commandSource,"gamerule advance_time false");commands.performPrefixedCommand(commandSource,"gamemode creative @a");server.getPlayerList().getPlayers().forEach(player->player.setNoGravity(true));commands.performPrefixedCommand(commandSource,"item replace entity @a weapon.mainhand with minecraft:torch");commands.performPrefixedCommand(commandSource,"summon pig "+origin.getX()+" "+origin.getY()+" "+(origin.getZ()+5)+" {NoAI:1b}");
                });
                world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
                context.runOnClient(client->{client.player.setYRot(Float.parseFloat(System.getProperty("lumen.packMatrixYaw","0")));client.player.setXRot(Float.parseFloat(System.getProperty("lumen.packMatrixPitch","20")));});
                var dimensions=Arrays.stream(System.getProperty("lumen.packMatrixDimensions","minecraft:overworld,minecraft:the_nether,minecraft:the_end").split(",")).map(String::strip).filter(s->!s.isEmpty()).toList();
                for(Path archive:packs){String file=archive.getFileName().toString();
                    boolean loadingScreen = Boolean.getBoolean("lumen.packMatrixLoadingScreen");
                    if (loadingScreen) {
                        context.runOnClient(client -> { try { LumenShaderManager.INSTANCE.requestSelection(file, null); } catch (Exception e) { throw new AssertionError(e); } });
                        context.waitFor(client -> !(client.gui.screen() instanceof org.enyo.lumen.client.gui.ShaderLoadingScreen), 6000);
                    }
                    boolean selected=loadingScreen;
                    for(String dimension:dimensions){
                        String heading=file+" / "+dimension;
                        try{
                            if (!selected) context.runOnClient(client->LumenShaderManager.INSTANCE.off());
                            int cameraY=dimension.equals("minecraft:overworld")?origin.getY():80;
                            world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"execute as @a in "+dimension+" run tp @s "+origin.getX()+" "+cameraY+" "+origin.getZ()));
                            context.waitFor(client->client.level!=null&&client.level.dimension().identifier().toString().equals(dimension),400);world.getConnection().waitForChunksRender();
                            if (!selected) context.runOnClient(client->{try{if(reference)IrisReference.selectPack(file);else {if(!options.isEmpty())LumenShaderManager.INSTANCE.applyPackOptions(file,options);LumenShaderManager.INSTANCE.select(file);}}catch(Exception e){throw new AssertionError(e);}});
                            if(!reference)context.waitFor(client->{var manager=LumenShaderManager.INSTANCE;var renderer=manager.activeRenderer();return renderer!=null&&renderer.preparationComplete()||manager.status().startsWith("Lumen disabled:");},2400);
                            context.waitTicks(settleTicks);verify(context,file);context.takeScreenshot("lumen-pack-"+file.replaceAll("[^A-Za-z0-9]","_")+"-"+dimension.substring(10));
                            results.add(heading+(reference?": IRIS REFERENCE CHECK PASS (world image readback; visual comparison required)":": LIVE GPU CHECK PASS (final image readback; visual parity not certified)"));
                            selected=true;
                        }catch(Throwable e){LumenClient.LOGGER.warn("Pack matrix failure: "+heading,e);selected=false;String detail=e.getMessage();for(Throwable cause=e.getCause();cause!=null;cause=cause.getCause())detail=cause.getMessage();results.add(heading+": FAIL: "+detail);}
                        Files.createDirectories(output.getParent());Files.writeString(output,String.join("\n",results));LumenClient.LOGGER.info("PACK_MATRIX: {}",results.getLast());
                    }
                }
                context.runOnClient(client->LumenShaderManager.INSTANCE.off());
                if(reference)context.runOnClient(client->{try{IrisReference.off();}catch(Exception e){throw new AssertionError(e);}});
            }
            for(var archive:hashes.entrySet())if(!Arrays.equals(archive.getValue(),MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(archive.getKey()))))throw new AssertionError("Original archive changed: "+archive.getKey());
        }catch(Exception e){throw new AssertionError(e);}
        if(results.stream().anyMatch(line->line.contains(": FAIL:")))throw new AssertionError(String.join("\n",results));
        LumenClient.LOGGER.info("LUMEN_PACK_MATRIX: PASS ({} archive/dimension combinations)",results.size());
    }
    private static void verify(ClientGameTestContext context,String expected)throws java.io.IOException{
        var done=new AtomicBoolean();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->{var manager=LumenShaderManager.INSTANCE;var renderer=manager.activeRenderer();
            boolean reference=Boolean.getBoolean("lumen.packMatrixIrisReference");
            if(reference){try{IrisReference.verify();}catch(Exception e){throw new AssertionError(e);}}
            else if(renderer==null||!manager.selectedPackInfo().fileName().equals(expected))throw new AssertionError(manager.status());
            var image=reference?client.gameRenderer.mainRenderTarget().getColorTexture():renderer.targetTexture("legacyFinal");long bytes=(long)image.getWidth(0)*image.getHeight(0)*image.getFormat().blockSize();
            var buffer=RenderSystem.getDevice().createBuffer(()->"Pack matrix readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,bytes);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(image,buffer,0,()->{
                try(var mapped=buffer.map(true,false)){
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());
                    if(data.remaining()!=bytes)throw new AssertionError("Incomplete final GPU image");
                    if(image.getFormat()==com.mojang.blaze3d.GpuFormat.RGBA16_FLOAT){for(int i=0;i<bytes;i+=2)if(!Float.isFinite(Float.float16ToFloat(data.getShort(i))))throw new AssertionError("Non-finite final GPU image");}
                    else if(image.getFormat()!=com.mojang.blaze3d.GpuFormat.RGBA8_UNORM)throw new AssertionError("Unexpected final image format: "+image.getFormat());
                }
                catch(Throwable e){error.set(e);}finally{buffer.close();done.set(true);}
            },0);
        });
        context.waitFor(client->done.get(),400);if(error.get()!=null)throw new AssertionError(error.get());
        if(!Boolean.getBoolean("lumen.packMatrixIrisReference")&&Boolean.getBoolean("lumen.packMatrixDiagnostics"))for(String name:List.of("colortex1","colortex2","colortex3","colortex4","colortex5","colortex7","colortex13","WorldDepth","OpaqueDepth","GLWorldDepth","GLOpaqueDepth","GLLegacyDepth"))diagnostic(context,expected,name);
    }
    private static void diagnostic(ClientGameTestContext context,String pack,String name){
        var done=new AtomicBoolean();
        context.runOnClient(client->{
            var renderer=LumenShaderManager.INSTANCE.activeRenderer();
            final com.mojang.blaze3d.textures.GpuTexture image;
            try{image=name.startsWith("GL")?renderer.originalDepthTexture(name.substring(2)):name.endsWith("Depth")?renderer.snapshotTexture(name):renderer.targetTexture(name);}
            catch(RuntimeException unavailable){done.set(true);return;}
            var original=name.equals("colortex1")?renderer.originalStorageBuffer(0):null;
            var storageCopy=original==null?null:RenderSystem.getDevice().createBuffer(()->"Pack buffer diagnostic",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,Math.min(original.size(),128));
            if(storageCopy!=null)RenderSystem.getDevice().createCommandEncoder().copyToBuffer(original.slice(0,storageCopy.size()),storageCopy.slice());
            long bytes=(long)image.getWidth(0)*image.getHeight(0)*image.getFormat().blockSize();
            var buffer=RenderSystem.getDevice().createBuffer(()->"Pack diagnostic",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,bytes);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(image,buffer,0,()->{
                try(var mapped=buffer.map(true,false)){
                    if(storageCopy!=null)try(var storage=storageCopy.map(true,false)){
                        var values=storage.data().order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();var floats=new ArrayList<Float>();while(values.hasRemaining())floats.add(values.get());
                        LumenClient.LOGGER.info("PACK_BUFFER_DIAGNOSTIC {} binding0={}",pack,floats);
                    }
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());String format=image.getFormat().name();
                    Path dump=client.gameDirectory.toPath().getParent().resolve(".work/pack-image-diagnostics");Files.createDirectories(dump);
                    String dimension=client.level.dimension().identifier().getPath();
                    try(var channel=java.nio.channels.FileChannel.open(dump.resolve(dimension+"-"+name+"-"+image.getWidth(0)+"x"+image.getHeight(0)+"-"+format+".bin"),StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE)){var copy=data.duplicate();while(copy.hasRemaining())channel.write(copy);}
                    int step=format.contains("16")?2:format.contains("32")?4:1;double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;long nonzero=0,nonfinite=0;
                    for(int offset=0;offset<bytes;offset+=step){double value=step==2?(format.endsWith("UNORM")?Short.toUnsignedInt(data.getShort(offset))/65535.0:format.endsWith("SNORM")?Math.max(-1.0,data.getShort(offset)/32767.0):format.endsWith("UINT")?Short.toUnsignedInt(data.getShort(offset)):format.endsWith("SINT")?data.getShort(offset):Float.float16ToFloat(data.getShort(offset))):step==4?(format.endsWith("UINT")?Integer.toUnsignedLong(data.getInt(offset)):format.endsWith("SINT")?data.getInt(offset):data.getFloat(offset)):data.get(offset)&255;
                        if(!Double.isFinite(value))nonfinite++;else{min=Math.min(min,value);max=Math.max(max,value);if(value!=0)nonzero++;}}
                    LumenClient.LOGGER.info("PACK_IMAGE_DIAGNOSTIC {} {} {}: min={}, max={}, nonzero={}, nonfinite={}",pack,name,format,min,max,nonzero,nonfinite);
                }catch(Throwable failure){LumenClient.LOGGER.warn("Pack image diagnostic failed",failure);}finally{if(storageCopy!=null)storageCopy.close();buffer.close();done.set(true);}
            },0);
        });
        context.waitFor(client->done.get(),400);
    }
}
