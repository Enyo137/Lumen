package org.enyo.lumen.client.gui;

import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Loaded by Sodium's optional entrypoint, never by the vanilla client. */
public final class LumenSodiumConfig implements ConfigEntryPoint {
    @Override public void registerConfigLate(ConfigBuilder builder) {
        builder.registerOwnModOptions().setName("Lumen")
                .setColorTheme(builder.createColorTheme().setBaseThemeRGB(0x70C6FF))
                .addPage(builder.createExternalPage().setName(Component.literal("Shader Packs"))
                        .setScreenConsumer(parent -> Minecraft.getInstance().gui.setScreen(LumenGui.shaderPacks(parent))))
                .addPage(builder.createExternalPage().setName(Component.literal("Vegetation"))
                        .setScreenConsumer(parent -> Minecraft.getInstance().gui.setScreen(new VegetationScreen(parent))))
                .addPage(builder.createExternalPage().setName(Component.literal("Player Rendering"))
                        .setScreenConsumer(parent -> Minecraft.getInstance().gui.setScreen(new PlayerRenderingScreen(parent))));
    }
}
