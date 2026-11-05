package org.enyo.lumen.client.dev;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.concurrent.atomic.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.*;
import org.enyo.lumen.client.*;
import org.enyo.lumen.client.render.*;

/** Real deferred model and item draws must populate three independently tagged stages. */
public final class GeometryWorldSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment() || !Boolean.getBoolean("lumen.geometrySmokeTest")) return;
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var origin = context.computeOnClient(client -> client.player.blockPosition());
            world.getServer().runOnServer(server -> {
                var source = server.createCommandSourceStack();
                server.getCommands().performPrefixedCommand(source, "time set noon");
                // Visible name tags exercise the depthless see-through geometry pass.
                server.getCommands().performPrefixedCommand(source, "summon minecraft:pig " + (origin.getX()-2) + " " + origin.getY() + " " + (origin.getZ()+4) + " {NoAI:1b,Silent:1b,CustomName:'Lumen depthless regression',CustomNameVisible:1b}");
                server.overworld().setBlock(origin.offset(1,0,3), Blocks.CHEST.defaultBlockState(), 3);
                for (int x=-5;x<=5;x++) for(int z=-2;z<=7;z++) server.overworld().setBlock(origin.offset(x,-1,z),Blocks.QUARTZ_BLOCK.defaultBlockState(),3);
            });
            world.getConnection().waitForClientboundPackets();
            world.getConnection().waitForChunksRender();
            context.runOnClient(client -> {
                client.player.setYRot(0); client.player.setXRot(15);
                client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Items.DIAMOND_SWORD));
                try { LumenShaderManager.INSTANCE.select("Lumen-Geometry"); LumenShaderManager.INSTANCE.profile("STAGES"); }
                catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitTicks(20);
            context.takeScreenshot("lumen-geometry-initial");
            verify(context, true);
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.profile("STAGES"); }
                catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitTicks(5); verify(context, true);
            context.takeScreenshot("lumen-geometry-stages");
            // Empty hand renders the player arm through the hand stage as well.
            context.runOnClient(client -> client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY));
            context.waitTicks(15); verify(context, true);
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.reload(); }
                catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitTicks(10); verify(context, true);
            var reload = context.computeOnClient(client -> client.reloadResourcePacks());
            context.waitFor(client -> reload.isDone(), 400); reload.join();
            context.waitFor(client -> client.gui.overlay() == null, 400);
            context.waitTicks(10); verify(context, true);
            // Fail after other models have been prepared; all deferred draws must fall back safely.
            context.runOnClient(client -> {
                try {
                    var root = client.gameDirectory.toPath().resolve("shaderpacks");
                    var source = root.resolve("Lumen-Geometry"); var destination = root.resolve("Lumen-Geometry-Invalid");
                    try (var paths = java.nio.file.Files.walk(source)) {
                        for (var path : paths.toList()) {
                            var target = destination.resolve(source.relativize(path));
                            if (java.nio.file.Files.isDirectory(path)) java.nio.file.Files.createDirectories(target);
                            else java.nio.file.Files.copy(path,target,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                    var manifest = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(destination.resolve("lumen.json"))).getAsJsonObject();
                    manifest.getAsJsonObject("blockEntity").addProperty("fragment","shaders/bad.frag");
                    java.nio.file.Files.writeString(destination.resolve("lumen.json"),manifest.toString());
                    java.nio.file.Files.writeString(destination.resolve("shaders/bad.frag"),"#version 450\ninvalid geometry shader syntax;\n");
                    LumenShaderManager.INSTANCE.select("Lumen-Geometry-Invalid");
                } catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitTicks(5);
            context.runOnClient(client -> {
                if (LumenShaderManager.INSTANCE.activeRenderer() != null || !LumenShaderManager.INSTANCE.status().contains("disabled")) throw new AssertionError("Invalid stage did not safely disable Lumen");
                try { LumenShaderManager.INSTANCE.select("Lumen-Geometry"); LumenShaderManager.INSTANCE.profile("STAGES"); }
                catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitTicks(10); verify(context, true);
            // A chest held in first person must remain hand geometry, not block-entity geometry.
            context.runOnClient(client -> client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Items.CHEST)));
            context.waitTicks(20); verify(context, true);
            context.takeScreenshot("lumen-geometry-held-chest");
            context.runOnClient(client -> client.gameRenderer.mainRenderTarget().resize(640,360));
            context.waitTicks(5); verify(context, true);
            world.getServer().runOnServer(server -> {
                server.overworld().setBlock(origin.offset(1,0,3),Blocks.AIR.defaultBlockState(),3);
                // Move the pig before killing it so dropped items cannot remain in the view.
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"tp @e[type=minecraft:pig] " + (origin.getX()+128) + " " + origin.getY() + " " + origin.getZ());
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"kill @e[type=minecraft:pig]");
            });
            world.getConnection().waitForClientboundPackets();
            world.getConnection().waitForChunksRender();
            context.waitTicks(35); verify(context, false);
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.off(); }
                catch (Exception e) { throw new AssertionError(e); }
                if (LumenShaderManager.INSTANCE.activeRenderer() != null) throw new AssertionError("Off did not release geometry renderer");
                client.gameRenderer.mainRenderTarget().resize(client.getWindow().getWidth(),client.getWindow().getHeight());
            });
        }
        LumenClient.LOGGER.info("LUMEN_GEOMETRY_SMOKE: PASS (entity, block entity, held item, empty hand, held chest, MRT, profiles, pack/resource reload, resize, removal clearing and Off)");
    }
    private static void verify(ClientGameTestContext context, boolean worldModels) {
        AtomicBoolean completed = new AtomicBoolean(); AtomicReference<Throwable> error = new AtomicReference<>();
        context.runOnClient(client -> {
            var renderer = LumenShaderManager.INSTANCE.activeRenderer();
            if (renderer == null) throw new AssertionError("Geometry inactive: " + LumenShaderManager.INSTANCE.status());
            for (var stage : java.util.List.of(GeometryStage.ENTITY,GeometryStage.BLOCK_ENTITY,GeometryStage.HAND)) if (renderer.geometryPipelineCount(stage) == 0) throw new AssertionError("Missing " + stage + " draw pipeline");
            var texture = renderer.targetTexture("geometryData");
            int pixels = texture.getWidth(0)*texture.getHeight(0);
            var buffer = RenderSystem.getDevice().createBuffer(() -> "Geometry readback", GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,pixels*16);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,buffer,0,() -> {
                try (var mapped=buffer.map(true,false)) {
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder()); int[] counts = new int[4];
                    for(int i=0;i<pixels;i++) {
                        float id=data.getFloat(i*16), coverage=data.getFloat(i*16+12);
                        if(!Float.isFinite(id) || id != Math.rint(id) || id<0 || id>3) throw new AssertionError("Invalid stage id: "+id);
                        counts[(int)id]++;
                        if(id>0 && coverage != 1) throw new AssertionError("Invalid material coverage");
                    }
                    LumenClient.LOGGER.info("Geometry pixels: background={}, entities={}, blockEntities={}, hand={}",counts[0],counts[1],counts[2],counts[3]);
                    if(counts[3]<20) throw new AssertionError("No first-person hand material pixels");
                    if(worldModels && (counts[1]<20 || counts[2]<20)) throw new AssertionError("Missing entity/block-entity material pixels");
                    if(!worldModels && (counts[1]!=0 || counts[2]!=0)) throw new AssertionError("Removed world models left stale material pixels");
                } catch(Throwable t) { error.set(t); }
                finally { buffer.close(); completed.set(true); }
            },0);
        });
        context.waitFor(client -> completed.get(),400);
        if(error.get()!=null) throw new AssertionError("Geometry GPU readback failed",error.get());
        verifyMaterials(context);
    }
    private static void verifyMaterials(ClientGameTestContext context) {
        AtomicInteger completed = new AtomicInteger(); AtomicReference<Throwable> error = new AtomicReference<>();
        context.runOnClient(client -> {
            var renderer = LumenShaderManager.INSTANCE.activeRenderer();
            for(String name : new String[]{"geometryNormal", "geometryAlbedo", "geometryDepth"}) {
                var texture = renderer.targetTexture(name); int pixels = texture.getWidth(0)*texture.getHeight(0);
                int stride = name.equals("geometryNormal") ? 8 : 4;
                var buffer = RenderSystem.getDevice().createBuffer(() -> "Geometry material readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,pixels*stride);
                RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,buffer,0,() -> {
                    try(var mapped=buffer.map(true,false)) {
                        var data=mapped.data().order(java.nio.ByteOrder.nativeOrder()); int written=0;
                        for(int i=0;i<pixels;i++) {
                            int offset=i*stride;
                            if(name.equals("geometryNormal")) {
                                float coverage=Float.float16ToFloat(data.getShort(offset+6));
                                if(coverage>0.5f) {
                                    float x=Float.float16ToFloat(data.getShort(offset)),y=Float.float16ToFloat(data.getShort(offset+2)),z=Float.float16ToFloat(data.getShort(offset+4));
                                    float length=x*x+y*y+z*z;
                                    if(!Float.isFinite(length) || length<0.98 || length>1.02) throw new AssertionError("Invalid view normal: "+length);
                                    written++;
                                }
                            } else if(name.equals("geometryDepth")) {
                                float depth=data.getFloat(offset);
                                if(!Float.isFinite(depth) || depth<0 || depth>1) throw new AssertionError("Invalid material depth: "+depth);
                                if(depth>0) written++;
                            } else if(Byte.toUnsignedInt(data.get(offset+3))>25) written++;
                        }
                        if(written<20) throw new AssertionError("Empty material attachment: "+name);
                    } catch(Throwable t) { error.compareAndSet(null,t); }
                    finally { buffer.close(); completed.incrementAndGet(); }
                },0);
            }
        });
        context.waitFor(client -> completed.get()==3,400);
        if(error.get()!=null) throw new AssertionError("Geometry material readback failed",error.get());
    }
}
