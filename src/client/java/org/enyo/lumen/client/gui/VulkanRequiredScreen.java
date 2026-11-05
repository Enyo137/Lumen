package org.enyo.lumen.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.PreferredGraphicsApi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.TextAlignment;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Shown instead of the pack list on OpenGL, like Iris' placeholder on Vulkan: switch the backend and close, or go back. */
public final class VulkanRequiredScreen extends Screen {
    private final Screen parent;
    private MultiLineLabel message;
    public VulkanRequiredScreen(Screen parent) { super(Component.literal("Lumen")); this.parent = parent; }
    @Override protected void init() {
        super.init();
        message = MultiLineLabel.create(font, Component.literal("Lumen cannot run when using OpenGL. Would you like to switch to Vulkan?\nThis will close your game."), width - 50);
        int y = 100 + (message.getLineCount() + 1) * 9;
        addRenderableWidget(Button.builder(Component.literal("Switch"), button -> switchToVulkan()).bounds(width / 2 - 155, y, 150, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Return"), button -> onClose()).bounds(width / 2 + 5, y, 150, 20).build());
        // Player rendering works on OpenGL too, so it stays reachable here.
        addRenderableWidget(Button.builder(Component.literal("Player Rendering..."), button -> minecraft.gui.setScreen(new PlayerRenderingScreen(this)))
                .bounds(width / 2 - 155, y + 36, 310, 20).build());
    }
    private void switchToVulkan() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.options.preferredGraphicsBackend().set(PreferredGraphicsApi.VULKAN);
        minecraft.options.save();
        if (minecraft.isLocalServer() && minecraft.getSingleplayerServer() != null) minecraft.getSingleplayerServer().halt(true);
        minecraft.disconnectWithSavingScreen();
        minecraft.stop();
    }
    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        super.extractRenderState(graphics, x, y, delta);
        graphics.centeredText(font, title, width / 2, 50, 0xFFFFFFFF);
        message.visitLines(TextAlignment.CENTER, width / 2, 70, 9, graphics.textRenderer());
    }
    @Override public void onClose() { minecraft.gui.setScreen(parent); }
}
