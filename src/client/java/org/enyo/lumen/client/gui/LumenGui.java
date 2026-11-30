package org.enyo.lumen.client.gui;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.enyo.lumen.client.render.VulkanPackRenderer;

public final class LumenGui {
    private LumenGui() {}
    public static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {

            if (screen instanceof net.minecraft.client.gui.screens.options.VideoSettingsScreen) {
                Screens.getWidgets(screen).add(Button.builder(Component.literal("Lumen Settings"),
                        button -> client.gui.setScreen(settings(screen)))
                        .bounds(width - 155, 5, 150, 20).build());
            }
        });
    }

    public static Screen settings(Screen parent) { return new LumenSettingsScreen(parent); }

    public static Screen shaderPacks(Screen parent) {
        return VulkanPackRenderer.isVulkan() ? new LumenPackScreen(parent) : new VulkanRequiredScreen(parent);
    }
}
