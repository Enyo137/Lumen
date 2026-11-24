package org.enyo.lumen.client.dev;

import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import org.enyo.lumen.client.*;

/** Repeatable, isolated flower-field captures. Screenshots require human visual review. */
public final class VegetationSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if(!Boolean.getBoolean("lumen.vegetationSmokeTest"))return;
        context.runOnClient(client->{if(!org.enyo.lumen.client.render.VulkanPackRenderer.isVulkan())throw new AssertionError("Benchmark requires native Vulkan; fallback is a failure");});
        if(!FabricLoader.getInstance().isModLoaded("sodium"))throw new AssertionError("Vegetation test requires Sodium");
        if(FabricLoader.getInstance().isModLoaded("distanthorizons"))throw new AssertionError("Remove DH from the isolated profile");
        context.runOnClient(client -> verifyCacheLayout());
        int renderDistance=Integer.getInteger("lumen.benchmark.renderDistance",12);
        int sampleTicks=Integer.getInteger("lumen.benchmark.sampleTicks",60);
        int warmupTicks=Integer.getInteger("lumen.benchmark.warmupTicks",40);
        int width=Integer.getInteger("lumen.benchmark.width",1280),height=Integer.getInteger("lumen.benchmark.height",720);
        boolean terrain=Boolean.getBoolean("lumen.benchmark.terrain");
        int[] distances=java.util.Arrays.stream(System.getProperty("lumen.benchmark.distances","8,24,48,96").split(",")).mapToInt(Integer::parseInt).toArray();
        if(renderDistance<2||renderDistance>32||sampleTicks<60||warmupTicks<0||width<320||height<240)throw new IllegalArgumentException("Invalid benchmark configuration");
        context.runOnClient(client->{client.options.mipmapLevels().set(Integer.getInteger("lumen.vegetationMips",4));client.updateMaxMipLevel(Integer.getInteger("lumen.vegetationMips",4));client.options.enableVsync().set(false);client.options.framerateLimit().set(260);client.getFramerateLimitTracker().onInputReceived();client.getWindow().setWindowed(width,height);client.framebufferSizeChanged();});
        LumenClient.LOGGER.info("LUMEN_BENCHMARK: renderDistance={}, requestedSize={}x{}, sampleTicks={}, warmupTicks={}, fixture={}",renderDistance,width,height,sampleTicks,warmupTicks,terrain?"normal-seed-1":"flower-field");
        var initialReload=context.computeOnClient(client->client.reloadResourcePacks());
        context.waitFor(client->initialReload.isDone(),1200);initialReload.join();context.waitFor(client->client.gui.overlay()==null,1200);
        if(FabricLoader.getInstance().isModLoaded("sodium-extra"))context.runOnClient(client->{
            var id=net.minecraft.resources.Identifier.fromNamespaceAndPath("sodium","blocks/block_layer_opaque");
            String vertex=org.enyo.lumen.client.render.PipelineShaders.nativeSource(id,com.mojang.blaze3d.shaders.ShaderType.VERTEX);
            String fragment=org.enyo.lumen.client.render.PipelineShaders.nativeSource(id,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT);
            for(String varying:new String[]{"v_PlanarDistance","v_SodiumExtraCylindricalDistance"})
                if(!vertex.contains(varying)||!fragment.contains(varying))throw new AssertionError("Sodium Extra fog interface lost: "+varying);
            LumenClient.LOGGER.info("LUMEN_VEGETATION: Sodium Extra fog varyings preserved in both stages");
        });
        var builder=context.worldBuilder();
        if(terrain)builder.adjustSettings(settings->settings.setWorldType(new net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.WorldTypeEntry(
            settings.getSettings().worldgenLoadContext().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET).getOrThrow(net.minecraft.world.level.levelgen.presets.WorldPresets.NORMAL))));
        try(var world=builder.create()) {
            world.getConnection().waitForChunksRender(false);
            var origin=new net.minecraft.core.BlockPos(0,100,0);
            context.runOnClient(client->{client.options.renderDistance().set(renderDistance);client.options.broadcastOptions();});
            world.getServer().runOnServer(server->{
                server.getPlayerList().setViewDistance(renderDistance);
                var level=server.overworld();
                for(int x=-12;x<=12;x++)for(int z=0;z<32;z++) {
                    level.setBlock(origin.offset(x,-1,z),Blocks.GRASS_BLOCK.defaultBlockState(),3);
                    for(int y=0;y<4;y++)level.setBlock(origin.offset(x,y,z),Blocks.AIR.defaultBlockState(),3);
                    level.setBlock(origin.offset(x,0,z),(z%4==0?Blocks.SHORT_GRASS:Blocks.OXEYE_DAISY).defaultBlockState(),3);
                }
                level.setBlock(origin.offset(-13,0,8),Blocks.OAK_LEAVES.defaultBlockState(),3);
                var commands=server.getCommands();var source=server.createCommandSourceStack();
                commands.performPrefixedCommand(source,"time set noon");commands.performPrefixedCommand(source,"weather clear");
                commands.performPrefixedCommand(source,"gamemode creative @a");
                server.getPlayerList().getPlayers().forEach(player->player.setNoGravity(true));
            });
            world.getConnection().waitForClientboundPackets();
            String packs=System.getProperty("lumen.vegetationPacks","");
            var variants=new java.util.ArrayList<String>();variants.add("");for(String pack:packs.split(","))if(!pack.isBlank())variants.add(pack);
            for(String pack:variants) {
                context.runOnClient(client->{try{if(pack.isBlank())LumenShaderManager.INSTANCE.off();else LumenShaderManager.INSTANCE.select(pack);}catch(Exception e){throw new AssertionError(e);}});
                if(!pack.isBlank())context.waitFor(client->{var r=LumenShaderManager.INSTANCE.activeRenderer();return r!=null&&r.preparationComplete();},2400);
                for(int distance:distances) {
                    world.getServer().runOnServer(server->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"tp @a "+(origin.getX()+.5)+" "+(origin.getY()+1.2)+" "+(origin.getZ()-distance+.5)+" 0 3"));
                    world.getConnection().waitForClientboundPackets();context.waitFor(client->client.level.getChunkSource().getChunk(-1,0,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false)!=null&&client.level.getChunkSource().getChunk(0,1,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false)!=null,1200);context.waitFor(client->client.gui.overlay()==null,1200);context.waitTicks(40);
                    String name="vegetation-"+(pack.isBlank()?"off":pack.replaceAll("[^A-Za-z0-9]","_"))+"-"+distance;
                    context.runOnClient(client->{var atlas=client.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTextureView();if(Integer.getInteger("lumen.vegetationMips",4)==0&&atlas.mipLevels()!=1)throw new AssertionError("Mipmap diagnostic still has "+atlas.mipLevels()+" levels");});
                    context.takeScreenshot(name+"-still");
                    context.waitTicks(warmupTicks);
                    if(terrain){
                        // Test distant loaded chunks explicitly; the setting alone is not evidence of load.
                        context.waitFor(client->{
                            if(client.options.getEffectiveRenderDistance()!=renderDistance)return false;
                            var pos=client.player.chunkPosition();var chunks=client.level.getChunkSource();
                            int edge=renderDistance-1;
                            return chunks.getChunk(pos.x()+edge,pos.z(),net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false)!=null
                                &&chunks.getChunk(pos.x()-edge,pos.z(),net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false)!=null
                                &&chunks.getChunk(pos.x(),pos.z()+edge,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false)!=null
                                &&chunks.getChunk(pos.x(),pos.z()-edge,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false)!=null;
                        },6000);
                        world.getConnection().waitForChunksRender(false,2400);
                        context.waitTicks(warmupTicks);
                    }
                    context.runOnClient(client->LumenClient.LOGGER.info("LUMEN_BENCHMARK_SCENE {}: loadedChunks={}, effectiveDistance={}, framebuffer={}x{}, renderer={}",name,
                        client.level.getChunkSource().getLoadedChunksCount(),client.options.getEffectiveRenderDistance(),client.gameRenderer.mainRenderTarget().width,client.gameRenderer.mainRenderTarget().height,
                        com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().backendName()));
                    if(pack.isBlank()){
                        boolean testOcclusion=org.enyo.lumen.client.render.TerrainOptions.OCCLUSION;
                        // Compare full-detail world depth; clouds have no depth, and mobs are removed.
                        world.getServer().runOnServer(server->{var commands=server.getCommands();var source=server.createCommandSourceStack();commands.performPrefixedCommand(source,"kill @e[type=!minecraft:player]");commands.performPrefixedCommand(source,"gamerule minecraft:spawn_mobs false");});
                        world.getConnection().waitForClientboundPackets();context.waitTicks(10);
                        context.runOnClient(client->{org.enyo.lumen.client.render.TerrainOptions.OCCLUSION=false;org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS=false;});context.waitTicks(5);
                        var baseline=context.computeOnClient(client->TerrainDepthParity.capture());context.waitFor(client->baseline.isDone(),600);
                        long wouldSkipBefore=context.computeOnClient(client->org.enyo.lumen.client.render.TerrainOcclusion.wouldSkip);
                        long rejectedBefore=context.computeOnClient(client->org.enyo.lumen.client.render.TerrainOcclusion.rejected);
                        context.runOnClient(client->{org.enyo.lumen.client.render.TerrainOptions.OCCLUSION=testOcclusion;org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS=true;});context.waitTicks(30);
                        if (testOcclusion && terrain && renderDistance >= 24 && distance == 24) {
                            context.waitFor(client->org.enyo.lumen.client.render.TerrainOcclusion.wouldSkip>wouldSkipBefore,600);
                            long skipped=context.computeOnClient(client->org.enyo.lumen.client.render.TerrainOcclusion.rejected)-rejectedBefore;
                            if ((skipped>0)!=org.enyo.lumen.client.render.TerrainOcclusion.SKIP_DRAWS) {
                                throw new AssertionError("Terrain query mode drew an unexpected number of batches: "+skipped);
                            }
                        }
                        var optimized=context.computeOnClient(client->TerrainDepthParity.capture());context.waitFor(client->optimized.isDone(),600);
                        TerrainDepthParity.compare(baseline.join(),optimized.join());
                        LumenClient.LOGGER.info("LUMEN_TERRAIN_DEPTH_PARITY: PASS ({} pixels)",baseline.join().length);
                    }
                    context.runOnClient(client->VegetationFrameTimings.reset(name+"-still"));context.waitTicks(sampleTicks);context.runOnClient(client->VegetationFrameTimings.report());
                    context.runOnClient(client->LumenClient.LOGGER.info(
                            "LUMEN_TERRAIN_QUERIES issued={}, results={}, hidden={}, expired={}, wouldSkip={}, rejectedDraws={}, candidateDrawCommands={}",
                            org.enyo.lumen.client.render.TerrainOcclusion.queries, org.enyo.lumen.client.render.TerrainOcclusion.results,
                            org.enyo.lumen.client.render.TerrainOcclusion.hiddenResults, org.enyo.lumen.client.render.TerrainOcclusion.expiredResults,
                            org.enyo.lumen.client.render.TerrainOcclusion.wouldSkip, org.enyo.lumen.client.render.TerrainOcclusion.rejected,
                            org.enyo.lumen.client.render.TerrainOcclusion.candidateDrawCommands));
                    if(Boolean.getBoolean("lumen.benchmark.compareTerrain")&&pack.isBlank()){
                        boolean occlusion=org.enyo.lumen.client.render.TerrainOptions.OCCLUSION;
                        boolean lists=org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS;
                        for(int round=0;round<2;round++)for(int index=0;index<3;index++){
                            int mode=round==0?index:2-index;
                            context.runOnClient(client->{org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS=mode>0;org.enyo.lumen.client.render.TerrainOptions.OCCLUSION=mode==2;});
                            context.waitTicks(40);
                            String label=name+"-"+new String[]{"native-lists","cached-lists","cached-occlusion"}[mode]+"-"+round;
                            context.runOnClient(client->VegetationFrameTimings.reset(label));context.waitTicks(sampleTicks);context.runOnClient(client->VegetationFrameTimings.report());
                        }
                        context.runOnClient(client->{org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS=lists;org.enyo.lumen.client.render.TerrainOptions.OCCLUSION=occlusion;});
                    }
                    // Same path in every variant; camera movement has no frame-dependent culling noise.
                    context.runOnClient(client->VegetationFrameTimings.reset(name+"-moving"));
                    for(int step=0;step<sampleTicks;step++) {
                        final float yaw=((step%60)-30)*.05f;
                        context.runOnClient(client->client.player.setYRot(yaw));context.waitTicks(1);
                    }
                    context.runOnClient(client->VegetationFrameTimings.report());context.takeScreenshot(name+"-moving");
                    // Screens draw over the live world; the inventory also draws the player model.
                    context.runOnClient(client->client.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player)));context.waitTicks(20);
                    context.runOnClient(client->VegetationFrameTimings.reset(name+"-inventory"));context.waitTicks(sampleTicks);context.runOnClient(client->VegetationFrameTimings.report());
                    context.takeScreenshot(name+"-inventory");context.runOnClient(client->client.gui.setScreen(null));
                    if(Boolean.getBoolean("lumen.benchmark.profile")&&!pack.isBlank()){
                        // Record separately, after timing, so profiler overhead is not in the FPS samples.
                        try(var recording=new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"))){
                            recording.start();context.waitTicks(200);recording.stop();
                            var destination=java.nio.file.Path.of(".work","profiles",name+".jfr");java.nio.file.Files.createDirectories(destination.getParent());recording.dump(destination);
                            LumenClient.LOGGER.info("LUMEN_BENCHMARK_PROFILE: {}",destination.toAbsolutePath());
                        }catch(Exception failure){throw new IllegalStateException("Benchmark JFR capture failed",failure);}
                    }
                }
            }
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
            var reload=context.computeOnClient(client->client.reloadResourcePacks());
            context.waitFor(client->reload.isDone(),1200);reload.join();context.waitFor(client->client.gui.overlay()==null,1200);
            context.waitFor(client->client.level.getChunkSource().getChunk(-1,0,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false)!=null&&client.level.getChunkSource().getChunk(0,1,net.minecraft.world.level.chunk.status.ChunkStatus.FULL,false)!=null,1200);context.waitFor(client->client.gui.overlay()==null,1200);context.waitTicks(40);context.takeScreenshot("vegetation-after-reload");
            context.runOnClient(client->{try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
        }
        if(Integer.getInteger("lumen.vegetationMips",4)>0 && org.enyo.lumen.client.render.VegetationOptions.coverage && org.enyo.lumen.client.render.VegetationDiagnostics.oxeyeMips.get()==0)throw new AssertionError("Oxeye coverage correction was never executed");
        LumenClient.LOGGER.info("VEGETATION_MIPS: oxeye levels={}, summed correction elapsed={} ms",org.enyo.lumen.client.render.VegetationDiagnostics.oxeyeMips.get(),org.enyo.lumen.client.render.VegetationDiagnostics.mipNanos.get()/1e6);
        VegetationSwapProof.run(context);
        LumenClient.LOGGER.info("LUMEN_VEGETATION: PASS (scene and reload exercised; visual review required)");
    }

    private static void verifyCacheLayout() {
        boolean compact = org.enyo.lumen.client.render.TerrainOptions.CACHE_LOCALITY;
        int expectedSlots = compact ? 5 : 33;
        try {
            var region = new RenderRegion(0, 0, 0, null);
            for (String name : java.util.List.of("sectionRenderData", "cachedBatches")) {
                var field = RenderRegion.class.getDeclaredField(name);
                field.setAccessible(true);
                var map = field.get(region);
                var keys = map.getClass().getDeclaredField("key");
                keys.setAccessible(true);
                int slots = ((Object[]) keys.get(map)).length;
                if (slots != expectedSlots) throw new AssertionError(name + " has " + slots + " slots, expected " + expectedSlots);
            }
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Cannot inspect Sodium region maps", exception);
        }
        long slab = SectionRenderDataUnsafe.allocateHeap(RenderRegion.REGION_SIZE);
        try {
            int alignment = compact ? 64 : 8;
            if (slab % alignment != 0) throw new AssertionError("Section slab is not aligned to " + alignment + " bytes");
            if (SectionRenderDataUnsafe.heapPointer(slab, 1) - slab != 48) throw new AssertionError("Section record stride changed");
            LumenClient.LOGGER.info("LUMEN_TERRAIN_CACHE: verified {} map slots, {}-byte alignment and 48-byte records",
                    expectedSlots, alignment);
        } finally {
            SectionRenderDataUnsafe.freeHeap(slab);
        }
    }
}
