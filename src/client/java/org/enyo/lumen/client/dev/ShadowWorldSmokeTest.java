package org.enyo.lumen.client.dev;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.concurrent.atomic.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import org.enyo.lumen.client.*;

/** Roof outside the camera view must still occlude ground seen by the player. */
public final class ShadowWorldSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment() || !Boolean.getBoolean("lumen.shadowSmokeTest")) return;
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var origin = context.computeOnClient(client -> client.player.blockPosition());
            world.getServer().runOnServer(server -> {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
                var level = server.overworld();
                for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) {
                    level.setBlock(origin.offset(x,-1,z),Blocks.QUARTZ_BLOCK.defaultBlockState(),3);
                }
                for (int x = -1; x <= 1; x++) for (int z = 1; z <= 2; z++) {
                    level.setBlock(origin.offset(x,5,z),Blocks.STONE.defaultBlockState(),3);
                }
                level.setBlock(origin.offset(5,4,3),Blocks.OAK_LEAVES.defaultBlockState(),3);
            });
            world.getConnection().waitForClientboundPackets();
            world.getConnection().waitForChunksRender();
            context.runOnClient(client -> {
                client.player.setYRot(0); client.player.setXRot(55);
                try { LumenShaderManager.INSTANCE.select("Lumen-Shadows"); }
                catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitTicks(15);
            context.takeScreenshot("lumen-shadow-initial");
            int roofShadowPixels = verify(context, true);
            context.takeScreenshot("lumen-directional-shadows");
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.profile("VISIBILITY"); }
                catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitTicks(5); verify(context, true);
            context.takeScreenshot("lumen-shadow-visibility");
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.reload(); client.reloadResourcePacks(); }
                catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitFor(client -> client.gui.overlay() == null, 400);
            context.waitTicks(10); verify(context, true);
            world.getServer().runOnServer(server -> {
                for (int x=-1;x<=1;x++) for(int z=1;z<=2;z++) server.overworld().setBlock(origin.offset(x,5,z),Blocks.AIR.defaultBlockState(),3);
            });
            world.getConnection().waitForClientboundPackets();
            world.getConnection().waitForChunksRender();
            context.waitTicks(10);
            int remainingShadowPixels = verify(context,true,false);
            if (remainingShadowPixels >= roofShadowPixels / 2) throw new AssertionError("Removed roof still casts a shadow");
            world.getServer().runOnServer(server -> {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set midnight");
            });
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(10); verify(context, false);
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.off(); }
                catch (Exception e) { throw new AssertionError(e); }
            });
        }
        LumenClient.LOGGER.info("LUMEN_SHADOW_SMOKE: PASS (terrain depth, off-camera roof shadow, lit receivers, roof removal, profiles, pack/resource reload, nighttime clearing and Off)");
    }
    private static int verify(ClientGameTestContext context, boolean day) { return verify(context,day,day); }
    private static int verify(ClientGameTestContext context, boolean day, boolean expectRoof) {
        AtomicInteger completed = new AtomicInteger(); AtomicReference<Throwable> error = new AtomicReference<>();
        AtomicInteger shadowPixels = new AtomicInteger();
        context.runOnClient(client -> {
            var renderer = LumenShaderManager.INSTANCE.activeRenderer();
            if (renderer == null || renderer.shadows() == null) throw new AssertionError("Shadows inactive: " + LumenShaderManager.INSTANCE.status());
            var shadows = renderer.shadows();
            if (day && (!shadows.camera.valid || shadows.casterSections == 0)) throw new AssertionError("No daytime casters: " + shadows.camera.direction);
            for (boolean depth : new boolean[]{true,false}) {
                var texture = depth ? shadows.depthTexture() : renderer.targetTexture("shadowDebug");
                int pixels = texture.getWidth(0) * texture.getHeight(0), stride = depth ? 4 : 16;
                var buffer = RenderSystem.getDevice().createBuffer(() -> "Shadow readback", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, pixels * stride);
                RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,buffer,0,() -> {
                    try (var mapped = buffer.map(true,false)) {
                        var data = mapped.data().order(java.nio.ByteOrder.nativeOrder());
                        int written=0, lit=0, shadowed=0;
                        float maximum=0, minimum=1; double total=0; int receivers=0;
                        for (int i=0;i<pixels;i++) {
                            float value = data.getFloat(i*stride);
                            if (!Float.isFinite(value) || value<0 || value>1) throw new AssertionError("Invalid shadow value: "+value);
                            if (depth) { if(value < 1) written++; }
                            else if (data.getFloat(i*stride+12) > 0.5f) {
                                maximum=Math.max(maximum,value); minimum=Math.min(minimum,value); total+=value; receivers++;
                                if(value < 0.5f) shadowed++; if(value > 0.99f) lit++;
                            }
                        }
                        if (depth && day && written < 100) throw new AssertionError("Empty shadow depth map");
                        if (depth && !day && written != 0) throw new AssertionError("Stale nighttime shadow depth");
                        if (!depth) LumenClient.LOGGER.info("Shadow visibility min={}, max={}, mean={}, receivers={}",minimum,maximum,total/Math.max(1,receivers),receivers);
                        if (!depth && day && ((expectRoof && shadowed < 100) || lit < 100)) throw new AssertionError("Missing shadow/lit receivers: shadowed="+shadowed+", lit="+lit);
                        if (!depth) shadowPixels.set(shadowed);
                        if (!depth && !day && shadowed != 0) throw new AssertionError("Nighttime receivers still shadowed");
                        LumenClient.LOGGER.info("LUMEN_SHADOW_SMOKE: depth={}, day={}, written={}, shadowed={}, lit={}",depth,day,written,shadowed,lit);
                    } catch(Throwable e) {error.compareAndSet(null,e);}
                    finally { buffer.close(); completed.incrementAndGet(); }
                },0);
            }
        });
        context.waitFor(client -> completed.get()==2,400);
        if(error.get()!=null) throw new AssertionError("Shadow readback failed",error.get());
        return shadowPixels.get();
    }
}
