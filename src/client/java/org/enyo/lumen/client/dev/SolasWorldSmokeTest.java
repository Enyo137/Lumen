package org.enyo.lumen.client.dev;

import java.util.*;
import java.util.concurrent.atomic.*;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import org.enyo.lumen.client.*;
import org.enyo.lumen.client.render.*;

/** Full unchanged Solas source, live world factories and GPU readback, never a rewritten subset. */
public final class SolasWorldSmokeTest implements FabricClientGameTest {
    public void runTest(ClientGameTestContext context){
        if(!FabricLoader.getInstance().isDevelopmentEnvironment()||!Boolean.getBoolean("lumen.solasSmokeTest")&&!IrisReference.ACTIVE)return;
        boolean lightingRegression=Boolean.getBoolean("lumen.sodiumLightingSmokeTest");
        boolean originalAo=context.computeOnClient(client->client.options.ambientOcclusion().get());
        boolean originalTransparency=context.computeOnClient(client->client.options.improvedTransparency().get());
        if(lightingRegression)context.runOnClient(client->{
            if(!FabricLoader.getInstance().isModLoaded("sodium"))throw new AssertionError("Lighting regression requires Sodium");
            client.options.ambientOcclusion().set(true);
            client.options.improvedTransparency().set(true);
        });
        try(var world=context.worldBuilder().create()){
            world.getConnection().waitForChunksRender();var origin=context.computeOnClient(client->client.player.blockPosition());
            world.getServer().runOnServer(server->{var level=server.overworld();
                for(int x=-8;x<=8;x++)for(int z=-5;z<=12;z++)level.setBlock(origin.offset(x,-1,z),Blocks.STONE.defaultBlockState(),3);
                level.setBlock(origin.offset(-3,0,5),Blocks.GLOWSTONE.defaultBlockState(),3);
                level.setBlock(origin.offset(3,0,5),Blocks.CHEST.defaultBlockState(),3);
                level.setBlock(origin.offset(4,0,3),Blocks.HAY_BLOCK.defaultBlockState(),3);
                level.setBlock(origin.offset(4,1,3),Blocks.OAK_BUTTON.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE,net.minecraft.world.level.block.state.properties.AttachFace.FLOOR),3);
                level.setBlock(origin.offset(3,0,3),Blocks.SHORT_GRASS.defaultBlockState(),3);
                level.setBlock(origin.offset(5,0,3),Blocks.SHORT_GRASS.defaultBlockState(),3);
                var tallPlants=List.of(Blocks.LILAC,Blocks.SUNFLOWER,Blocks.ROSE_BUSH,Blocks.PEONY,Blocks.TALL_GRASS,Blocks.LARGE_FERN);
                var half=net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF;
                for(int i=0;i<tallPlants.size();i++){
                    var pos=origin.offset(i-3,0,9);
                    level.setBlock(pos.below(),Blocks.GRASS_BLOCK.defaultBlockState(),3);
                    level.setBlock(pos,tallPlants.get(i).defaultBlockState().setValue(half,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER),3);
                    level.setBlock(pos.above(),tallPlants.get(i).defaultBlockState().setValue(half,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),3);
                    level.setBlock(pos.offset(0,0,1),Blocks.OAK_LOG.defaultBlockState(),3);
                    level.setBlock(pos.offset(0,1,1),Blocks.COBBLESTONE_WALL.defaultBlockState(),3);
                }
                level.setBlock(origin.offset(4,-1,9),Blocks.GRASS_BLOCK.defaultBlockState(),3);
                level.setBlock(origin.offset(4,0,9),Blocks.SNOW.defaultBlockState(),3);
                var signPos=origin.offset(2,0,3);level.setBlock(signPos,Blocks.OAK_SIGN.defaultBlockState(),3);
                if(level.getBlockEntity(signPos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign){
                    var lines=java.util.Arrays.stream(new String[]{"Lumen sign","Moving glyphs","Water / portal","0123456789"}).<net.minecraft.network.chat.Component>map(net.minecraft.network.chat.Component::literal).toList();
                    var text=new net.minecraft.world.level.block.entity.SignText(lines,lines,net.minecraft.world.item.DyeColor.BLACK,false);
                    sign.setText(text,net.minecraft.world.level.block.entity.SignTextSlot.FRONT);sign.setText(text,net.minecraft.world.level.block.entity.SignTextSlot.BACK);
                }
                level.setBlock(origin.offset(1,0,4),Blocks.WATER.defaultBlockState(),3);
                level.setBlock(origin.offset(1,0,4),Blocks.KELP.defaultBlockState(),3);
                for(int x=-6;x<=-3;x++)for(int y=2;y<=6;y++)level.setBlock(origin.offset(x,y,7),(x==-6||x==-3||y==2||y==6)?Blocks.OBSIDIAN.defaultBlockState():Blocks.NETHER_PORTAL.defaultBlockState(),2);
                level.setBlock(origin.offset(-2,0,4),Blocks.END_PORTAL.defaultBlockState(),2);
                var source=server.createCommandSourceStack();var commands=server.getCommands();
                commands.performPrefixedCommand(source,"time set noon");
                commands.performPrefixedCommand(source,"gamemode creative @a");
                commands.performPrefixedCommand(source,"item replace entity @a weapon.mainhand with minecraft:torch");
                commands.performPrefixedCommand(source,"summon pig "+origin.getX()+" "+origin.getY()+" "+(origin.getZ()+5)+" {NoAI:1b}");
            });
            world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
            context.runOnClient(client->{client.player.setYRot(0);client.player.setXRot(20);try{if(IrisReference.ACTIVE)IrisReference.select("LOW");else{
                client.getTextureManager().registerForNextReload(net.minecraft.resources.Identifier.withDefaultNamespace("textures/entity/cat/black.png"));
                LumenShaderManager.INSTANCE.select("Solas Shader V3.7b");LumenShaderManager.INSTANCE.profile("LOW");
                verifyTextureLifecycle();
            }}catch(Exception e){throw new AssertionError(e);}});
            waitPrepared(context);context.waitTicks(15);verify(context);if(!IrisReference.ACTIVE)verifyShadow(context);context.takeScreenshot("lumen-original-solas-day");
            if(lightingRegression){
                for(boolean ao:List.of(false,true)){
                    context.runOnClient(client->client.options.ambientOcclusion().set(ao));
                    world.getConnection().waitForChunksRender();context.waitTicks(15);
                    verify(context);verifyShadow(context);
                }
                LumenClient.LOGGER.info("LUMEN_SODIUM_LIGHTING_SMOKE: PASS (Solas shadows with improved transparency, AO enabled and chunk rebuilds after toggling AO)");
                LumenClient.LOGGER.info("LUMEN_SOLAS_SMOKE: PASS (Sodium lighting regression)");
                return;
            }
            if(Boolean.getBoolean("lumen.containerSmokeTest")){ContainerScreenSmoke.run(context);return;}
            context.runOnClient(client->{try{if(IrisReference.ACTIVE)IrisReference.select("MEDIUM");else verifyMenuApply(client);}catch(Exception e){throw new AssertionError(e);}});
            waitPrepared(context);context.waitTicks(20);verify(context);context.takeScreenshot("lumen-original-solas-medium-water");
            context.runOnClient(client->{client.player.setPos(client.player.getX()+0.5,client.player.getY(),client.player.getZ());});
            context.waitTicks(10);verify(context);context.takeScreenshot("lumen-original-solas-movement");
            if(Boolean.getBoolean("lumen.boatSmokeTest")){
                world.getServer().runOnServer(server->{var level=server.overworld();
                    for(int x=-8;x<=8;x++)for(int z=0;z<=15;z++){
                        level.setBlock(origin.offset(x,-4,z),Blocks.STONE.defaultBlockState(),3);
                        for(int y=-3;y<=-1;y++)level.setBlock(origin.offset(x,y,z),Blocks.WATER.defaultBlockState(),3);
                        for(int y=0;y<=2;y++)level.setBlock(origin.offset(x,y,z),Blocks.AIR.defaultBlockState(),3);
                    }
                    var commands=server.getCommands();var source=server.createCommandSourceStack();
                    commands.performPrefixedCommand(source,"tp @e[type=minecraft:pig] "+(origin.getX()+20)+" "+origin.getY()+" "+(origin.getZ()+20));
                    commands.performPrefixedCommand(source,"summon minecraft:oak_boat "+(origin.getX()+0.5)+" "+(origin.getY()-0.1)+" "+(origin.getZ()+5.5));
                    commands.performPrefixedCommand(source,"ride @a[limit=1] mount @e[type=minecraft:oak_boat,limit=1]");
                });
                world.getConnection().waitForClientboundPackets();world.getConnection().waitForChunksRender();
                context.waitFor(client->client.player.getVehicle() instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat,200);
                context.runOnClient(client->{if(client.player.getVehicle().getPassengers().size()!=1)throw new AssertionError("Boat water fixture has an unexpected passenger");});
                context.runOnClient(client->{client.player.setYRot(0);client.player.setXRot(80);});context.waitTicks(20);
                context.takeScreenshot("lumen-original-solas-boat-still");
                context.runOnClient(client->{BoatWaterMask.debugSkipNative=true;BoatWaterMask.debugDisableCutout=true;try{LumenShaderManager.INSTANCE.reload();}catch(Exception e){throw new AssertionError(e);}});
                waitPrepared(context);context.waitTicks(10);verifyBoatWater(context,true);context.takeScreenshot("lumen-original-solas-boat-no-mask");
                context.runOnClient(client->{BoatWaterMask.debugDisableCutout=false;try{LumenShaderManager.INSTANCE.reload();}catch(Exception e){throw new AssertionError(e);}});
                waitPrepared(context);context.waitTicks(10);verifyBoatWater(context,false);context.takeScreenshot("lumen-original-solas-boat-cutout");
                world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"execute as @e[type=minecraft:oak_boat,limit=1] at @s run tp @s ~0.5 ~ ~0.5 35 0"));
                world.getConnection().waitForClientboundPackets();context.waitTicks(10);context.takeScreenshot("lumen-original-solas-boat-moving");
                var previousInput=context.computeOnClient(client->client.player.input);
                context.runOnClient(client->client.player.input=new net.minecraft.client.player.ClientInput(){@Override public void tick(){keyPresses=new net.minecraft.world.entity.player.Input(true,false,false,true,false,false,false);moveVector=new net.minecraft.world.phys.Vec2(0,1);}});
                for(int frame=0;frame<4;frame++){context.waitTicks(2);verifyBoatWater(context,false);context.takeScreenshot("lumen-original-solas-boat-rowing-"+frame);}
                context.runOnClient(client->{client.player.input=previousInput;BoatWaterMask.debugSkipNative=false;});
                world.getServer().runOnServer(server->{var commands=server.getCommands();var source=server.createCommandSourceStack();commands.performPrefixedCommand(source,"ride @a[limit=1] dismount");commands.performPrefixedCommand(source,"tp @a "+origin.getX()+" "+origin.getY()+" "+origin.getZ());commands.performPrefixedCommand(source,"tp @e[type=minecraft:pig] "+origin.getX()+" "+origin.getY()+" "+(origin.getZ()+5));});
                world.getConnection().waitForClientboundPackets();context.runOnClient(client->{client.player.setYRot(0);client.player.setXRot(20);});
            }
            int pipelinesBefore=context.computeOnClient(client->IrisReference.ACTIVE?0:pipelineCount(LumenShaderManager.INSTANCE.activeRenderer()));
            for(float yaw:new float[]{90,180,270,0}){context.runOnClient(client->client.player.setYRot(yaw));context.waitTicks(2);}
            for(String item:List.of("diamond_sword","shield","oak_sign","chest","torch")){
                world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"item replace entity @a weapon.mainhand with minecraft:"+item));
                world.getConnection().waitForClientboundPackets();context.waitTicks(5);
            }
            world.getServer().runOnServer(server->{var source=server.createCommandSourceStack();
                for(String entity:List.of("zombie","cow","sheep"))server.getCommands().performPrefixedCommand(source,"summon "+entity+" "+origin.getX()+" "+origin.getY()+" "+(origin.getZ()+6)+" {NoAI:1b}");
            });
            world.getConnection().waitForClientboundPackets();context.waitTicks(10);verify(context);
            if(!IrisReference.ACTIVE)context.runOnClient(client->{int after=pipelineCount(LumenShaderManager.INSTANCE.activeRenderer());if(after!=pipelinesBefore)throw new AssertionError("New held items/entities compiled pipelines during gameplay: "+pipelinesBefore+" -> "+after);});
            int particlesBefore=context.computeOnClient(client->IrisReference.ACTIVE?0:LumenShaderManager.INSTANCE.activeRenderer().geometryPipelineCount(GeometryStage.PARTICLE));
            world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"kill @e[type=minecraft:pig]"));
            world.getConnection().waitForClientboundPackets();context.waitTicks(30);verify(context);
            if(!IrisReference.ACTIVE)context.runOnClient(client->{if(LumenShaderManager.INSTANCE.activeRenderer().geometryPipelineCount(GeometryStage.PARTICLE)!=particlesBefore)throw new AssertionError("Mob death compiled a particle pipeline during gameplay");});
            world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set midnight"));
            world.getConnection().waitForClientboundPackets();context.waitTicks(5);verify(context);
            context.takeScreenshot("lumen-original-solas-night");
            context.runOnClient(client->{try{if(IrisReference.ACTIVE)IrisReference.reload();else LumenShaderManager.INSTANCE.reload();}catch(Exception e){throw new AssertionError(e);}});
            waitPrepared(context);context.waitTicks(5);verify(context);
            var dimensionRenderers = new java.util.HashMap<String, VulkanPackRenderer>();
            if (!IrisReference.ACTIVE) dimensionRenderers.put("minecraft:overworld", context.computeOnClient(client -> LumenShaderManager.INSTANCE.activeRenderer()));
            for(String dimension:IrisReference.ACTIVE?List.<String>of():List.of("minecraft:the_nether","minecraft:the_end","minecraft:overworld","minecraft:the_nether","minecraft:overworld")){
                world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"execute in "+dimension+" run tp @a "+origin.getX()+" "+(dimension.equals("minecraft:overworld")?origin.getY():100)+" "+origin.getZ()));
                context.waitFor(client->client.level!=null&&client.level.dimension().identifier().toString().equals(dimension),400);
                context.waitTicks(30);
                waitPrepared(context);
                var renderer=context.computeOnClient(client->{var r=LumenShaderManager.INSTANCE.activeRenderer();if(r==null)throw new AssertionError("Solas disabled in "+dimension+": "+LumenShaderManager.INSTANCE.status());return r;});
                var previousRenderer = dimensionRenderers.putIfAbsent(dimension, renderer);
                if (previousRenderer != null && previousRenderer != renderer) throw new AssertionError("Dimension renderer was rebuilt on return to " + dimension);
                verifyImage(context,renderer,false);context.takeScreenshot("lumen-original-solas-"+dimension.substring(10));
            }
            context.runOnClient(client->{try{if(IrisReference.ACTIVE)IrisReference.off();else LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
            context.waitTicks(5);context.takeScreenshot("lumen-original-solas-off");
        }finally{
            if(lightingRegression)context.runOnClient(client->{
                client.options.ambientOcclusion().set(originalAo);
                client.options.improvedTransparency().set(originalTransparency);
            });
        }
        LumenClient.LOGGER.info(IrisReference.ACTIVE?"LUMEN_IRIS_REFERENCE: PASS":"LUMEN_SOLAS_SMOKE: PASS (original geometry/portals, LOW/MEDIUM water, GPU depth conversion, movement, mob death, day/night, reload and three dimensions)");
    }
    private static void verify(ClientGameTestContext context){
        if(IrisReference.ACTIVE){context.runOnClient(client->{try{IrisReference.verify();}catch(Exception e){throw new AssertionError(e);}});return;}
        var renderer=context.computeOnClient(client->{var r=LumenShaderManager.INSTANCE.activeRenderer();if(r==null)throw new AssertionError("Solas failed: "+LumenShaderManager.INSTANCE.status());
            if(r.terrainPipelineCount()==0||r.geometryPipelineCount(GeometryStage.ENTITY)==0||r.geometryPipelineCount(GeometryStage.HAND)==0||r.shadows().casterSections==0)throw new AssertionError("Missing original runtime stages");return r;});
        verifyImage(context,renderer,true);verifyImage(context,renderer,false);
    }
    private static void waitPrepared(ClientGameTestContext context){if(!IrisReference.ACTIVE)context.waitFor(client->{var renderer=LumenShaderManager.INSTANCE.activeRenderer();return renderer!=null&&renderer.preparationComplete();},1200);}
    private static void verifyTextureLifecycle()throws Exception{
        try(var materials=new PbrTextures(LumenShaderManager.INSTANCE.selectedPackInfo())){
            var id=net.minecraft.resources.Identifier.fromNamespaceAndPath("lumen","texture_lifecycle_probe");
            try(var lazy=new net.minecraft.client.renderer.texture.SimpleTexture(id)){materials.request(id,lazy);}
            var released=new net.minecraft.client.renderer.texture.DynamicTexture(()->"Released PBR probe",new com.mojang.blaze3d.platform.NativeImage(1,1,false));
            materials.request(id,released);released.close();materials.beginFrame();
        }
        LumenClient.LOGGER.info("Solas PBR preparation: uninitialized and released queued views safely skipped");
    }
    private static void verifyMenuApply(net.minecraft.client.Minecraft client)throws Exception{
        var manager=LumenShaderManager.INSTANCE;var previous=manager.activeRenderer();
        var options=new org.enyo.lumen.client.gui.LumenOptionsScreen(null);client.gui.setScreen(options);options.onClose();
        var selection=new org.enyo.lumen.client.gui.LumenPackScreen(null);client.gui.setScreen(selection);selection.onClose();
        if(manager.activeRenderer()!=previous)throw new AssertionError("Closing unchanged menus rebuilt Solas");
        options=new org.enyo.lumen.client.gui.LumenOptionsScreen(null);client.gui.setScreen(options);
        var profile=options.getClass().getDeclaredMethod("stageProfile",String.class);profile.setAccessible(true);profile.invoke(options,"MEDIUM");options.onClose();
        if(!(client.gui.screen() instanceof org.enyo.lumen.client.gui.ShaderLoadingScreen)||manager.activeRenderer()!=null)throw new AssertionError("Closing options did not defer compilation to its loading screen");
        var pack=manager.selectedPackInfo();
        for(var entry:pack.profiles().get("MEDIUM").entrySet())if(!pack.optionValues().get(entry.getKey()).equals(pack.options().get(entry.getKey()).validate(entry.getValue())))throw new AssertionError("Menu close lost option "+entry.getKey());
        LumenClient.LOGGER.info("Solas menu close: staged MEDIUM profile applied; unchanged exits retained the renderer");
    }
    private static void verifyBoatWater(ClientGameTestContext context,boolean expectFlooded){
        var done=new AtomicBoolean();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->{
            var image=LumenShaderManager.INSTANCE.activeRenderer().targetTexture("colortex3");
            if(image.getFormat()!=com.mojang.renderpearl.api.GpuFormat.RGBA16_UNORM)throw new AssertionError("Unexpected Solas water mask format");
            int width=image.getWidth(0),height=image.getHeight(0);
            var buffer=RenderSystem.getDevice().createBuffer(()->"Solas boat water mask readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,(long)width*height*8);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(image,buffer,0,()->{
                try(var mapped=buffer.map(true,false)){
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());int inside=0,outside=0;
                    for(int y=0;y<height;y++)for(int x=0;x<width;x++){
                        float blue=Short.toUnsignedInt(data.getShort((y*width+x)*8+4))/65535f;
                        if(Math.abs(blue-0.8f)>0.01f)continue;
                        if(Math.abs(x-width/2)<8&&Math.abs(y-height/2)<8)inside++;else outside++;
                    }
                    if(expectFlooded?inside<200:inside!=0)throw new AssertionError("Boat water mask: flooded="+expectFlooded+", interior water pixels="+inside);
                    if(outside<100)throw new AssertionError("Boat cutout removed surrounding water");
                    LumenClient.LOGGER.info("LUMEN_BOAT_WATER_MASK: PASS (flooded={}, interior={}, surrounding={})",expectFlooded,inside,outside);
                }catch(Throwable t){error.set(t);}finally{buffer.close();done.set(true);}
            },0);
        });
        context.waitFor(client->done.get(),400);if(error.get()!=null)throw new AssertionError("Solas boat water validation",error.get());
    }
    private static int pipelineCount(VulkanPackRenderer renderer){return java.util.Arrays.stream(GeometryStage.values()).mapToInt(renderer::geometryPipelineCount).sum()+renderer.shadows().pipelineCount();}
    private static void verifyShadow(ClientGameTestContext context){
        var done=new AtomicBoolean();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->{
            var shadows=LumenShaderManager.INSTANCE.activeRenderer().shadows();var image=shadows.depthTexture();
            int size=image.getWidth(0);var buffer=RenderSystem.getDevice().createBuffer(()->"Solas shadow mesh readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,(long)size*size*4);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(image,buffer,0,()->{
                try(var mapped=buffer.map(true,false)){
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());int written=0;float min=1,max=0;
                    for(int i=0;i<size*size;i++){float z=data.getFloat(i*4);if(!Float.isFinite(z)||z<0||z>1)throw new AssertionError("Invalid original shadow depth");if(z<1){written++;min=Math.min(min,z);max=Math.max(max,z);}}
                    if(written<100)throw new AssertionError("Caster submissions produced no shadow mesh depth: "+written);
                    LumenClient.LOGGER.info("Solas shadow mesh depth: {} pixels, {}..{}, {} terrain sections, {} entities, {} block entities",written,min,max,shadows.casterSections,shadows.casterEntities,shadows.casterBlockEntities);
                }catch(Throwable t){error.set(t);}finally{buffer.close();done.set(true);}
            },0);
        });
        context.waitFor(client->done.get(),400);if(error.get()!=null)throw new AssertionError("Solas shadow mesh validation",error.get());
    }
    private static void verifyImage(ClientGameTestContext context,VulkanPackRenderer renderer,boolean terrainDepth){
        var done=new AtomicBoolean();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->{var image=terrainDepth?renderer.snapshotTexture("OpaqueDepth"):renderer.targetTexture("legacyFinal");var width=image.getWidth(0);var height=image.getHeight(0);var buffer=RenderSystem.getDevice().createBuffer(()->"Solas output readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,(long)width*height*(terrainDepth?8:image.getFormat().blockSize()));
            if(terrainDepth)RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(renderer.originalDepthTexture("OpaqueDepth"),buffer,(long)width*height*4,()->{},0);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(image,buffer,0,()->{
                try(var mapped=buffer.map(true,false)){var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());int nonzero=0;
                    for(int i=0;i<width*height;i++){
                        float value=terrainDepth?data.getFloat(i*4):Float.float16ToFloat(data.getShort(i*8))+Float.float16ToFloat(data.getShort(i*8+2))+Float.float16ToFloat(data.getShort(i*8+4));
                        if(!Float.isFinite(value))throw new AssertionError("Non-finite original Solas GPU output");if(value>(terrainDepth?0:0.02f))nonzero++;
                        if(terrainDepth){float glDepth=data.getFloat((width*height+i)*4);if(!Float.isFinite(glDepth)||Math.abs(value+glDepth-1)>0.000001f)throw new AssertionError("Original depth texture conversion differs at pixel "+i);}
                    }
                    if(nonzero<width*height/(terrainDepth?4:20))throw new AssertionError("Original Solas "+(terrainDepth?"terrain depth":"final color")+" is missing: "+nonzero+" / "+(width*height));
                }catch(Throwable t){error.set(t);}finally{buffer.close();done.set(true);}
            },0);
        });
        context.waitFor(client->done.get(),400);if(error.get()!=null)throw new AssertionError("Solas GPU validation",error.get());
    }
}
