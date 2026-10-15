package org.enyo.lumen.client.dev;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.VulkanPackRenderer;

/**
 * Distant Horizons LODs drawn by the original dh_terrain/dh_water programs on Vulkan. With a four-chunk
 * render distance, terrain seen beyond 64 blocks can only be LODs: they must reach the pack's dhDepthTex.
 */
public final class DistantHorizonsSmokeTest implements FabricClientGameTest {
    private static final List<String> PACKS=List.of("Solas Shader V3.7b","ComplementaryReimagined_r5.9.3.zip","Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip");
    private static final List<Path> SOURCES=List.of(Path.of(System.getProperty("user.home"),"Downloads"),Path.of(System.getProperty("user.home"),"AppData/Roaming/ModrinthApp/profiles/1.21.8/shaderpacks"));
    public void runTest(ClientGameTestContext context){
        if(!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("distanthorizons"))throw new AssertionError("Distant Horizons is not installed in the smoke profile");
        context.runOnClient(client->{if(!VulkanPackRenderer.isVulkan())throw new AssertionError("Distant Horizons smoke requires the Vulkan backend");});
        var results=new ArrayList<String>();
        try{
            Path target=context.computeOnClient(client->client.gameDirectory.toPath().resolve("shaderpacks"));Files.createDirectories(target);
            var packs=new ArrayList<String>();
            for(String pack:PACKS)for(Path folder:SOURCES)if(Files.exists(folder.resolve(pack))){copy(folder.resolve(pack),target.resolve(pack));packs.add(pack);break;}
            if(packs.isEmpty())throw new AssertionError("None of the DH packs are installed: "+PACKS);
            try(var world=context.worldBuilder().create()){
                world.getConnection().waitForChunksRender();
                var origin=context.computeOnClient(client->client.player.blockPosition());
                world.getServer().runOnServer(server->{var commands=server.getCommands();var source=server.createCommandSourceStack();
                    commands.performPrefixedCommand(source,"time set noon");commands.performPrefixedCommand(source,"weather clear");commands.performPrefixedCommand(source,"gamemode creative @a");
                    server.getPlayerList().getPlayers().forEach(player->player.setNoGravity(true));
                    commands.performPrefixedCommand(source,"tp @a "+origin.getX()+" "+(origin.getY()+40)+" "+origin.getZ());});
                world.getConnection().waitForClientboundPackets();
                // Looking 15 degrees down from 40 blocks up meets the ground about 150 blocks away: LOD-only terrain.
                context.runOnClient(client->{client.player.setYRot(0);client.player.setXRot(15);});
                world.getConnection().waitForChunksRender();
                context.waitTicks(Integer.getInteger("lumen.distantHorizonsWarmupTicks",600));
                context.takeScreenshot("lumen-dh-native");
                for(String pack:packs){
                    try{
                        context.runOnClient(client->{try{LumenShaderManager.INSTANCE.select(pack);}catch(Exception e){throw new AssertionError(e);}});
                        context.waitFor(client->{var manager=LumenShaderManager.INSTANCE;var renderer=manager.activeRenderer();return renderer!=null&&renderer.preparationComplete()||manager.status().startsWith("Lumen disabled:");},2400);
                        long before=context.computeOnClient(client->renderer(pack).distantHorizonsBuffers());
                        context.waitTicks(60);
                        long drawn=context.computeOnClient(client->renderer(pack).distantHorizonsBuffers())-before;
                        if(drawn==0)throw new AssertionError("The pack never drew a Distant Horizons LOD buffer");
                        double coverage=lodCoverage(context);
                        if(coverage<0.02)throw new AssertionError("LODs cover only "+coverage+" of dhDepthTex0");
                        context.takeScreenshot("lumen-dh-"+pack.replaceAll("[^A-Za-z0-9]","_"));
                        results.add(pack+": PASS ("+drawn+" LOD buffer draws in 60 ticks, "+Math.round(coverage*100)+"% LOD depth coverage)");
                    }catch(Throwable e){LumenClient.LOGGER.warn("Distant Horizons smoke failure: "+pack,e);results.add(pack+": FAIL: "+e.getMessage());}
                    LumenClient.LOGGER.info("DH_SMOKE: {}",results.getLast());
                }
                context.runOnClient(client->{try{LumenShaderManager.INSTANCE.off();}catch(Exception e){throw new AssertionError(e);}});
            }
        }catch(java.io.IOException e){throw new AssertionError(e);}
        if(results.stream().anyMatch(line->line.contains(": FAIL:")))throw new AssertionError(String.join("\n",results));
        LumenClient.LOGGER.info("LUMEN_DH_SMOKE: PASS ({})",String.join("; ",results));
    }
    private static VulkanPackRenderer renderer(String pack){
        var manager=LumenShaderManager.INSTANCE;var renderer=manager.activeRenderer();
        try{if(renderer==null||!manager.selectedPackInfo().fileName().equals(pack))throw new AssertionError(manager.status());}
        catch(java.io.IOException e){throw new AssertionError(e);}
        return renderer;
    }
    /** Fraction of pixels where the converted LOD depth is nearer than the far plane. */
    private static double lodCoverage(ClientGameTestContext context){
        var done=new AtomicBoolean();var coverage=new AtomicReference<Double>();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->{
            var image=LumenShaderManager.INSTANCE.activeRenderer().originalDepthTexture("DistantDepth");
            long bytes=(long)image.getWidth(0)*image.getHeight(0)*4;
            var buffer=RenderSystem.getDevice().createBuffer(()->"DH depth readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,bytes);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(image,buffer,0,()->{
                try(var mapped=buffer.map(true,false)){
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();long near=0,total=data.remaining();
                    while(data.hasRemaining()){float depth=data.get();if(!Float.isFinite(depth))throw new AssertionError("Non-finite LOD depth");if(depth<0.99999f)near++;}
                    coverage.set((double)near/total);
                }catch(Throwable e){error.set(e);}finally{buffer.close();done.set(true);}
            },0);
        });
        context.waitFor(client->done.get(),400);
        if(error.get()!=null)throw new AssertionError(error.get());
        return coverage.get();
    }
    private static void copy(Path source,Path target)throws java.io.IOException{
        if(!Files.isDirectory(source)){Files.copy(source,target,StandardCopyOption.REPLACE_EXISTING);return;}
        try(var files=Files.walk(source)){for(Path file:files.toList()){Path destination=target.resolve(source.relativize(file).toString());
            if(Files.isDirectory(file))Files.createDirectories(destination);else Files.copy(file,destination,StandardCopyOption.REPLACE_EXISTING);}}
    }
}
