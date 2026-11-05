package org.enyo.lumen.client.dev;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.VulkanPackRenderer;

/** Opt-in integration test: creates a disposable world and reads actual terrain MRT images. */
public final class TerrainWorldSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment() || !Boolean.getBoolean("lumen.terrainSmokeTest")) return;
        context.runOnClient(client -> {
            if (!VulkanPackRenderer.isVulkan()) throw new AssertionError("Terrain test requires Vulkan.");
        });
        int originalWidth = context.computeOnClient(client -> client.gameRenderer.mainRenderTarget().width);
        int originalHeight = context.computeOnClient(client -> client.gameRenderer.mainRenderTarget().height);
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var origin = context.computeOnClient(client -> client.player.blockPosition());
            world.getServer().runOnServer(server -> {
                var level = server.overworld();
                for (int x = -3; x <= 3; x++) for (int y = 0; y < 3; y++) {
                    level.setBlock(origin.offset(x, y, 5), Blocks.OAK_LEAVES.defaultBlockState(), 3);
                }
                for (int x = -3; x <= 3; x++) for (int z = 1; z <= 4; z++) {
                    level.setBlock(origin.offset(x, -1, z), Blocks.QUARTZ_BLOCK.defaultBlockState(), 3);
                }
                level.setBlock(origin.offset(3, 0, 3), Blocks.WATER.defaultBlockState(), 3);
            });
            world.getConnection().waitForClientboundPackets();
            context.runOnClient(client -> {
                client.player.setYRot(0);
                client.player.setXRot(45);
                try {
                    LumenShaderManager.INSTANCE.select("Lumen-Terrain");
                    LumenShaderManager.INSTANCE.profile("LIGHTING");
                } catch (Exception exception) { throw new AssertionError(exception); }
            });
            context.waitTicks(15);
            world.getConnection().waitForChunksRender();
            verifyBuffers(context);
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.profile("NORMALS"); }
                catch (Exception exception) { throw new AssertionError(exception); }
            });
            context.waitTicks(5);
            verifyBuffers(context);
            context.takeScreenshot("lumen-terrain-normals");
            var reload = context.computeOnClient(client -> client.reloadResourcePacks());
            context.waitFor(client -> reload.isDone(), 600);
            reload.join();
            context.waitFor(client -> client.gui.overlay() == null, 600); // 26.3 skips world frames under the reload overlay.
            context.waitTicks(5);
            verifyBuffers(context);
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.reload(); }
                catch (Exception exception) { throw new AssertionError(exception); }
            });
            context.waitTicks(5);
            verifyBuffers(context);
            // Fabric virtualizes GLFW resize callbacks; exercise target lifetime
            // without physically resizing its Vulkan swapchain.
            context.runOnClient(client -> client.gameRenderer.mainRenderTarget().resize(640, 360));
            context.waitTicks(5);
            verifyBuffers(context);
            context.getInput().lookAt(0, -80);
            context.waitTicks(5);
            context.takeScreenshot("lumen-terrain-sky");
            verifyBuffers(context, false);
            context.getInput().lookAt(0, 45);
            context.waitTicks(5);
            verifyBuffers(context);
            context.runOnClient(client -> client.gameRenderer.mainRenderTarget().resize(originalWidth, originalHeight));
            context.waitTicks(10);
            verifyBuffers(context);
            context.runOnClient(client -> {
                try {
                    var repository = client.gameDirectory.toPath().resolve("shaderpacks");
                    var source = repository.resolve("Lumen-Terrain");
                    var destination = repository.resolve("Lumen-Terrain-Invalid");
                    try (var paths = java.nio.file.Files.walk(source)) {
                        for (var path : paths.toList()) {
                            var target = destination.resolve(source.relativize(path));
                            if (java.nio.file.Files.isDirectory(path)) java.nio.file.Files.createDirectories(target);
                            else java.nio.file.Files.copy(path, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                    java.nio.file.Files.writeString(destination.resolve("shaders/terrain.frag"), "#version 450\ninvalid terrain shader syntax;\n");
                    LumenShaderManager.INSTANCE.select("Lumen-Terrain-Invalid");
                } catch (Exception exception) { throw new AssertionError(exception); }
            });
            context.waitTicks(5);
            context.runOnClient(client -> {
                if (LumenShaderManager.INSTANCE.activeRenderer() != null || !LumenShaderManager.INSTANCE.status().contains("disabled")) {
                    throw new AssertionError("Invalid geometry shader did not safely disable Lumen.");
                }
                try {
                    LumenShaderManager.INSTANCE.select("Lumen-Terrain");
                    LumenShaderManager.INSTANCE.profile("LIGHTING");
                } catch (Exception exception) { throw new AssertionError(exception); }
            });
            context.waitTicks(5);
            verifyBuffers(context);
            context.runOnClient(client -> {
                try { LumenShaderManager.INSTANCE.off(); }
                catch (Exception exception) { throw new AssertionError(exception); }
            });
        }
        LumenClient.LOGGER.info("LUMEN_TERRAIN_SMOKE: PASS (world geometry, HDR, normals, albedo/light/depth, profiles, pack/resource reload, resize, clearing and invalid-shader recovery)");
    }

    private static void verifyBuffers(ClientGameTestContext context) {
        verifyBuffers(context, true);
    }

    private static void verifyBuffers(ClientGameTestContext context, boolean geometry) {
        AtomicInteger completed = new AtomicInteger();
        AtomicReference<Throwable> error = new AtomicReference<>();
        context.runOnClient(client -> {
            var renderer = LumenShaderManager.INSTANCE.activeRenderer();
            if (renderer == null || renderer.terrainPipelineCount() < 3) {
                throw new AssertionError("Solid/cutout/translucent terrain pipelines did not run: " + LumenShaderManager.INSTANCE.status());
            }
            for (String name : new String[]{"terrainHdr", "terrainNormal", "terrainAlbedo", "terrainLight", "terrainDepth"}) {
                var texture = renderer.targetTexture(name);
                int pixels = texture.getWidth(0) * texture.getHeight(0);
                boolean half = !name.equals("terrainAlbedo");
                boolean depth = name.equals("terrainDepth");
                int stride = half && !depth ? 8 : 4;
                var buffer = RenderSystem.getDevice().createBuffer(() -> "Terrain world readback " + name,
                        GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, pixels * stride);
                RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture, buffer, 0, () -> {
                    try (var mapped = buffer.map(true, false)) {
                        var data = mapped.data().order(java.nio.ByteOrder.nativeOrder());
                        int covered = 0; float maximum = 0;
                        for (int pixel = 0; pixel < pixels; pixel++) {
                            if (depth) {
                                float value = data.getFloat(pixel * stride);
                                if (!Float.isFinite(value) || value < 0 || value > 1) throw new AssertionError("Invalid terrain depth");
                                if (value > 0) covered++;
                                maximum = Math.max(maximum, value);
                                continue;
                            }
                            float alpha = half ? Float.float16ToFloat(data.getShort(pixel * stride + 6)) : (data.get(pixel * stride + 3) & 255) / 255f;
                            if (alpha < .5f) continue;
                            covered++;
                            float[] values = new float[3];
                            for (int channel = 0; channel < 3; channel++) {
                                values[channel] = half ? Float.float16ToFloat(data.getShort(pixel * stride + channel * 2)) : (data.get(pixel * stride + channel) & 255) / 255f;
                                if (!Float.isFinite(values[channel])) throw new AssertionError("Non-finite " + name);
                                maximum = Math.max(maximum, values[channel]);
                            }
                            if (name.equals("terrainNormal")) {
                                float length = values[0]*values[0] + values[1]*values[1] + values[2]*values[2];
                                if (Math.abs(length - 1) > .02f) throw new AssertionError("Invalid geometry normal length " + length);
                            }
                            if (name.equals("terrainLight") && (values[0] < 0 || values[0] > 1 || values[1] < 0 || values[1] > 1)) {
                                throw new AssertionError("Invalid lightmap coordinates");
                            }
                        }
                        if (geometry && covered < 100) throw new AssertionError("Terrain attachment has no meaningful geometry: " + name + ", " + covered);
                        if (!geometry && covered != 0) throw new AssertionError("Stale terrain attachment looking at sky: " + name + ", " + covered + " of " + pixels + " pixels, pitch " + net.minecraft.client.Minecraft.getInstance().player.getXRot());
                        if (geometry && name.equals("terrainHdr") && maximum <= 1) throw new AssertionError("Terrain HDR was clamped or not lit: " + maximum);
                        LumenClient.LOGGER.info("LUMEN_TERRAIN_SMOKE: {} verified, {} covered pixels, max {}", name, covered, maximum);
                    } catch (Throwable exception) { error.compareAndSet(null, exception); }
                    finally { buffer.close(); completed.incrementAndGet(); }
                }, 0);
            }
        });
        context.waitFor(client -> completed.get() == 5, 400);
        if (error.get() != null) throw new AssertionError("Terrain readback failed", error.get());
    }
}
