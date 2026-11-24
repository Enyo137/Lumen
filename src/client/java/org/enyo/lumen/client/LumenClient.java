package org.enyo.lumen.client;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LumenClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("lumen");

    @Override
    public void onInitializeClient() {
        try {
            LumenShaderManager.INSTANCE = new LumenShaderManager();
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->org.enyo.lumen.client.render.TerrainOcclusion.unload());
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> org.enyo.lumen.client.gui.ShaderLoadingScreen.runPendingJoin());
            if (org.enyo.lumen.client.compat.DistantHorizonsCompat.loaded()) net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> LumenShaderManager.INSTANCE.checkDistantHorizons());
            LumenCommands.register();
            LumenKeyBindings.register();
            org.enyo.lumen.client.gui.LumenGui.register();
            // After the translucent features, as Iris runs deferred after every entity: players (entity-
            // translucent skins) must be in depthtex1 and lit by deferred, or packs show them as ghosts
            // under water and terrain.
            net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register(context -> {
                if (LumenShaderManager.INSTANCE != null) LumenShaderManager.INSTANCE.captureOpaque(context.gameRenderer().mainRenderTarget());
            });
            LOGGER.info("Lumen initialized. Native packs: shaderpacks; commands: /lumen");
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment()
                    && Boolean.getBoolean("lumen.vulkanSmokeTest")) {
                org.enyo.lumen.client.dev.VulkanSmokeTest.register();
            }
        } catch (java.io.IOException exception) {
            LOGGER.error("Could not initialize Lumen's shader pack directory or settings", exception);
        }
    }
}
