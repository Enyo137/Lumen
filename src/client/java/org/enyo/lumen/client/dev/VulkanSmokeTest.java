package org.enyo.lumen.client.dev;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.enyo.lumen.client.render.VulkanPackRenderer;
import org.joml.Vector4f;

/** Opt-in development GPU test. Never runs in a production environment. */
public final class VulkanSmokeTest {
    private static final AtomicBoolean STARTED = new AtomicBoolean();
    private VulkanSmokeTest() { }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.isGameLoadFinished() && STARTED.compareAndSet(false, true)) {
                try {
                    if (!VulkanPackRenderer.isVulkan()) throw new IllegalStateException("Smoke test requires a real Vulkan device; fallback is a failure.");
                    var example = new ShaderPackRepository(client.gameDirectory.toPath().resolve("shaderpacks")).load("Lumen-Example");
                    String fragment = """
                            #version 450
                            layout(location=0) out vec4 fragColor;
                            layout(set=0,binding=0) uniform sampler2D SceneColor;
                            layout(set=0,binding=1) uniform sampler2D SceneDepth;
                            layout(std140,set=0,binding=2) uniform LumenFrame {
                                vec2 resolution; float elapsedSeconds; float reserved;
                            };
                            void main() {
                                ivec2 pixel = ivec2(gl_FragCoord.xy);
                                fragColor = vec4(texelFetch(SceneColor,pixel,0).r,
                                    texelFetch(SceneDepth,pixel,0).r, resolution.x / 255.0,
                                    elapsedSeconds >= 0.0 ? 1.0 : 0.0);
                            }
                            """;
                    var pack = new NativeShaderPack("smoke", "GPU smoke", example.vertexSource(), fragment);
                    org.enyo.lumen.client.render.SharedResourcesSmokeTest.run();
                    var renderer = new VulkanPackRenderer(pack);
                    renderer.preload();
                    var backend=(org.enyo.lumen.client.render.NativePipelineCache)((org.enyo.lumen.mixin.client.GpuDeviceAccessor)RenderSystem.getDevice()).lumen$getBackend();
                    long before=backend.lumen$pipelineReuseHits();
                    var duplicate=new VulkanPackRenderer(pack);
                    duplicate.preload();
                    if(backend.lumen$pipelineReuseHits()<=before)throw new AssertionError("Equivalent pipelines did not reuse native compilation");
                    renderer.close();
                    renderer=duplicate;
                    var liveRenderer=renderer;
                    org.enyo.lumen.client.render.MipmapSmokeTest.run(()->verify(client, liveRenderer, 32, () -> {
                        RenderSystem.getDevice().clearPipelineCache();
                        verify(client, liveRenderer, 64, () -> {
                            liveRenderer.close();
                            try {
                                LumenShaderManager.INSTANCE.select("Lumen-Example");
                                LumenShaderManager.INSTANCE.reload();
                                verifyExample(client);
                            } catch (Exception exception) { fail(client, exception); }
                        });
                    }));
                } catch (Exception exception) { fail(client, exception); }
            }
        });
    }

    private static TextureTarget scene(int width) {
        var scene = new TextureTarget("Lumen GPU smoke scene", width, 24, true, GpuFormat.RGBA8_UNORM);
        RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                scene.getColorTexture(), new Vector4f(0.25f, 0.5f, 0.75f, 1), scene.getDepthTexture(), 0.5);
        return scene;
    }

    private static void verify(Minecraft client, VulkanPackRenderer renderer, int width, Runnable next) {
        TextureTarget scene = scene(width);
        renderer.render(scene);
        read(client, scene, data -> {
            for (int pixel = 0; pixel < width * 24; pixel++) {
                check(data.get(pixel * 4) & 255, 64);
                check(data.get(pixel * 4 + 1) & 255, 128);
                check(data.get(pixel * 4 + 2) & 255, width);
                check(data.get(pixel * 4 + 3) & 255, 255);
            }
            LumenClient.LOGGER.info("LUMEN_GPU_SMOKE: verified color/depth/frame inputs and fullscreen coverage at {}x24", width);
        }, next);
    }

    private static void verifyExample(Minecraft client) {
        TextureTarget scene = scene(32);
        LumenShaderManager.INSTANCE.render(scene);
        read(client, scene, data -> {
            // CPU reference at the center for the example's saturation, contrast and warm tint.
            double luma = (64.0 * .2126 + 128.0 * .7152 + 191.0 * .0722) / 255.0;
            int[] input = {64, 128, 191};
            double[] tint = {1.03, 1.01, .98};
            double vignette = 1 - .14 * (Math.pow(16.5 / 32 - .5, 2) + Math.pow(12.5 / 24 - .5, 2));
            for (int channel = 0; channel < 3; channel++) {
                double value = ((luma + (input[channel] / 255.0 - luma) * 1.12 - .5) * 1.04 + .5) * tint[channel] * vignette;
                check(data.get((12 * 32 + 16) * 4 + channel) & 255, (int)Math.round(Math.clamp(value, 0, 1) * 255));
            }
            LumenClient.LOGGER.info("LUMEN_GPU_SMOKE: example output matches CPU reference");
        }, () -> {
            try { LumenShaderManager.INSTANCE.off(); }
            catch (java.io.IOException exception) { fail(client, exception); return; }
            NativeGraphSmokeTest.run(client);
        });
    }

    static void read(Minecraft client, TextureTarget scene, Check check, Runnable next) {
        var device = RenderSystem.getDevice();
        GpuBuffer buffer = device.createBuffer(() -> "Lumen smoke readback", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, scene.width * scene.height * 4);
        device.createCommandEncoder().copyTextureToBuffer(scene.getColorTexture(), buffer, 0, () -> {
            try {
                try (var mapped = buffer.map(true, false)) { check.run(mapped.data()); }
                buffer.close();
                scene.destroyBuffers();
                next.run();
            } catch (Exception exception) {
                buffer.close();
                scene.destroyBuffers();
                fail(client, exception);
            }
        }, 0);
    }

    static void check(int actual, int expected) {
        if (Math.abs(actual - expected) > 2) throw new IllegalStateException("GPU output mismatch: expected " + expected + ", got " + actual);
    }

    static void fail(Minecraft client, Exception exception) {
        LumenClient.LOGGER.error("LUMEN_GPU_SMOKE: FAIL", exception);
        client.stop();
    }

    @FunctionalInterface interface Check { void run(java.nio.ByteBuffer data); }
}
