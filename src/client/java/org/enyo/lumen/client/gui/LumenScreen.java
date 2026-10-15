package org.enyo.lumen.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.VulkanPackRenderer;

abstract class LumenScreen extends Screen {
    protected final Screen parent;
    protected String message = "";
    protected boolean failed;
    protected int page;
    protected LumenScreen(Screen parent, String title) { super(Component.literal(title)); this.parent = parent; }
    protected LumenShaderManager manager() { return LumenShaderManager.INSTANCE; }
    protected Button button(String label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(new LumenButton(label, x, y, w, false, action));
    }
    protected void perform(Action action) {
        try { action.run(); failed = false; message = "Saved"; }
        catch (Exception e) { failed = true; message = e.getMessage() == null ? e.toString() : e.getMessage(); }
        // Starting compilation replaces this screen. Do not parse its metadata
        // again before the new loading screen gets its first visible frame.
        if (minecraft.gui.screen() == this) rebuildWidgets();
    }
    protected int rows() { return Math.max(1, (height - 160) / 24); }
    protected void pages(int count) {
        int last = Math.max(0, (count - 1) / rows());
        page = Math.min(page, last);
        if (last == 0) return;
        button("Previous", width / 2 - 155, height - 83, 90, () -> { page--; rebuildWidgets(); }).active = page > 0;
        button((page + 1) + " / " + (last + 1), width / 2 - 60, height - 83, 120, () -> {}).active = false;
        button("Next", width / 2 + 65, height - 83, 90, () -> { page++; rebuildWidgets(); }).active = page < last;
    }
    @Override public void onClose() { minecraft.gui.setScreen(parent); }
    @Override public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        if (minecraft.level == null) extractPanorama(graphics, delta);
        graphics.fill(0, 0, width, height, 0xA0101010);
        graphics.fill(0, 0, width, 32, 0xA0000000);
        graphics.fill(0, height - 58, width, height, 0xC0000000);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        graphics.centeredText(font, title, width / 2, 8, 0xFFFFFFFF);
        String backend = message.isBlank() ? (VulkanPackRenderer.isVulkan() ? "Lumen - Vulkan" : "Select Vulkan in Video Settings and restart to enable Lumen.") : message;
        graphics.centeredText(font, font.plainSubstrByWidth(backend, width - 20), width / 2, 21, failed ? 0xFFFF7777 : 0xFFAAAAAA);
        if (!message.isBlank() && y >= 19 && y <= 31) graphics.setTooltipForNextFrame(font.split(Component.literal(message), Math.max(120, width - 40)), x, y);
        super.extractRenderState(graphics, x, y, delta);
    }
    @FunctionalInterface protected interface Action { void run() throws Exception; }
}
