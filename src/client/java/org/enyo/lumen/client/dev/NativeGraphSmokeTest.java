package org.enyo.lumen.client.dev;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.enyo.lumen.client.render.VulkanPackRenderer;
import org.joml.Vector4f;

final class NativeGraphSmokeTest {
    private NativeGraphSmokeTest() { }
    static void run(Minecraft client) {
        try {
            LumenShaderManager.INSTANCE.select("Lumen-Graph-Test");
            LumenShaderManager.INSTANCE.profile("DEFAULT");
            verify(client,32,new Vector4f(.25f,.5f,.75f,1),64,128,128,() ->
                verify(client,32,new Vector4f(.5f,.25f,.75f,1),112,80,128,() ->
                    verify(client,64,new Vector4f(.5f,.25f,.75f,1),128,64,128,() -> {
                        try {
                            LumenShaderManager.INSTANCE.option("GAIN","0.5");
                            verify(client,32,new Vector4f(.25f,.5f,.75f,1),128,255,128,() -> {
                                try {
                                    LumenShaderManager.INSTANCE.profile("NO_HISTORY");
                                    LumenShaderManager.INSTANCE.off();
                                    verifySnapshot(client);
                                } catch(Exception exception) { VulkanSmokeTest.fail(client,exception); }
                            });
                        } catch(Exception exception) { VulkanSmokeTest.fail(client,exception); }
                    })));
        } catch(Exception exception) { VulkanSmokeTest.fail(client,exception); }
    }

    private static void verify(Minecraft client,int width,Vector4f color,int red,int green,int blue,Runnable next) {
        try {
            var scene=new TextureTarget("Graph smoke",width,24,GpuFormat.RGBA8_UNORM,com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(scene.getColorTexture(),color,scene.getDepthTexture(),.5);
            LumenShaderManager.INSTANCE.render(scene);
            VulkanSmokeTest.read(client,scene,data -> {
                for(int pixel=0;pixel<width*24;pixel++) {
                    VulkanSmokeTest.check(data.get(pixel*4)&255,red);
                    VulkanSmokeTest.check(data.get(pixel*4+1)&255,green);
                    VulkanSmokeTest.check(data.get(pixel*4+2)&255,blue);
                    VulkanSmokeTest.check(data.get(pixel*4+3)&255,255);
                }
                LumenClient.LOGGER.info("LUMEN_GPU_SMOKE: graph output verified at {}x24: {},{},{}",width,red,green,blue);
            },next);
        } catch(Exception exception) { VulkanSmokeTest.fail(client,exception); }
    }

    private static void verifySnapshot(Minecraft client) throws IOException {
        var example=new ShaderPackRepository(client.gameDirectory.toPath().resolve("shaderpacks")).load("Lumen-Example");
        String fragment="""
                #version 450
                layout(location=0) out vec4 fragColor;
                uniform sampler2D SceneDepth;
                void main(){ fragColor=vec4(texelFetch(SceneDepth,ivec2(gl_FragCoord.xy),0).rrr,1.0); }
                """;
        var pack=new org.enyo.lumen.client.pack.NativeShaderPack("snapshot","Snapshot",example.vertexSource(),fragment);
        var renderer=new VulkanPackRenderer(pack);
        var scene=new TextureTarget("Snapshot smoke",32,24,GpuFormat.RGBA8_UNORM,com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
        var encoder=RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorAndDepthTextures(scene.getColorTexture(),new Vector4f(0,0,0,1),scene.getDepthTexture(),.75);
        renderer.captureWorld(scene);
        encoder.clearDepthTexture(scene.getDepthTexture(),0);
        renderer.render(scene);
        VulkanSmokeTest.read(client,scene,data -> {
            for(int pixel=0;pixel<32*24;pixel++) VulkanSmokeTest.check(data.get(pixel*4)&255,191);
            LumenClient.LOGGER.info("LUMEN_GPU_SMOKE: pre-hand world depth survives the hand depth clear");
        },() -> {
            renderer.close();
            LegacyPackSmokeTest.run(client);
        });
    }
}

