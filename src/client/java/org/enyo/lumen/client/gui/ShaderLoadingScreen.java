package org.enyo.lumen.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;

/** Presents before GPU preparation, both before joining and on an existing connection. */
public final class ShaderLoadingScreen extends Screen {
    private static final java.util.ArrayDeque<Runnable> JOINS = new java.util.ArrayDeque<>();
    public static void afterScreenEvents(Runnable action) { JOINS.addLast(action); }
    public static void runPendingJoin() {
        // World loading may pump ticks and clear the screen. Run after screen
        // tick events have returned, rather than inside Screen.tick().
        var join = JOINS.pollFirst(); if (join != null) join.run();
    }
    private final Runnable join;
    private final boolean joining;
    private final org.enyo.lumen.client.ShaderLoadingActivity activity = org.enyo.lumen.client.ShaderLoadingActivity.begin();
    private LumenShaderManager.ShaderLoading loading;
    private String failure;
    private boolean finished;
    private int renderedFrames, workedFrame;
    private boolean extracted;
    private final long started = System.nanoTime();

    public ShaderLoadingScreen(Runnable join) {
        this(join, true);
    }
    public ShaderLoadingScreen(Runnable completion, boolean joining) {
        super(Component.literal("Compiling shaders")); this.join = completion; this.joining = joining;
    }
    public void frameRendered() { if (extracted) { renderedFrames++; extracted = false; } }
    public int renderedFrames() { return renderedFrames; }
    public float progress() { return loading == null ? 0 : loading.progress(); }
    public static boolean beforeJoin(Minecraft client, Runnable join) {
        var manager = LumenShaderManager.INSTANCE;
        if (manager == null || !manager.needsJoinPreparation()) return false;
        client.gui.setScreen(new ShaderLoadingScreen(join));
        return true;
    }
    @Override protected void init() {
        addRenderableWidget(Button.builder(Component.literal(joining ? "Cancel · Join without shaders" : "Cancel · Continue without shaders"), button -> skip())
            .bounds(width / 2 - 150, height / 2 + 68, 300, 20).build());
        addRenderableWidget(Button.builder(singleDimensionLabel(), button -> {
                var manager = LumenShaderManager.INSTANCE;
                try { manager.setSingleDimension(!manager.singleDimension()); }
                catch (java.io.IOException exception) { LumenClient.LOGGER.warn("Could not save single-dimension setting", exception); }
                button.setMessage(singleDimensionLabel());
            })
            .bounds(width / 2 - 150, height / 2 + 92, 300, 20).build());
    }
    private static Component singleDimensionLabel() {
        return Component.literal("Only current dimension: " + (LumenShaderManager.INSTANCE.singleDimension() ? "ON" : "OFF"));
    }
    @Override public void tick() {
        if (finished || failure != null || renderedFrames < 2 || renderedFrames == workedFrame) return;
        workedFrame = renderedFrames;
        var thread = Thread.currentThread();
        int priority = thread.getPriority();
        try {
            // Minecraft's render thread uses maximum priority. Driver compilation
            // should share CPU time with desktop input, audio and network work.
            thread.setPriority(Math.min(priority, Thread.NORM_PRIORITY));
            if (loading == null) loading = LumenShaderManager.INSTANCE.beginJoinPreparation();
            long deadline = System.nanoTime() + 25_000_000;
            for (int batch = 0; batch < 256; batch++) {
                if (loading.advance()) { finished = true; enqueueCompletion(); break; }
                if (loading.progress() == 0 && loading.message().startsWith("Reading")) break;
                if (System.nanoTime() >= deadline) break;
            }
        } catch (RuntimeException exception) {
            failure = "Compilation failed. Cancel to continue without shaders.";
            if (loading != null) loading.close();
            LumenClient.LOGGER.error("Could not prepare shaders before joining", exception);
        } finally {
            thread.setPriority(priority);
        }
    }
    private void skip() {
        if (finished) return;
        if (loading != null) loading.close();
        try { LumenShaderManager.INSTANCE.off(); }
        catch (java.io.IOException exception) { failure = "Could not save shader settings: " + exception.getMessage(); return; }
        finished = true; enqueueCompletion();
    }
    private void enqueueCompletion() {
        JOINS.addLast(() -> { if (Minecraft.getInstance().gui.screen() == this) join.run(); });
    }
    @Override public void onClose() { skip(); }
    @Override public void removed() {
        activity.close();
        if (!finished) {
            if (loading != null) loading.close();
            LumenShaderManager.INSTANCE.abandonPreparation();
        }
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void extractBackground(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        graphics.fill(0, 0, width, height, 0xFF0C111B);
        graphics.fill(0, 0, width, 3, 0xFF7EE6CD);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float delta) {
        extracted = true;
        int center = height / 2;
        graphics.centeredText(font, Component.literal("L U M E N"), width / 2, center - 64, 0xFF7EE6CD);
        graphics.centeredText(font, title, width / 2, center - 32, 0xFFF1F5FA);
        String message = failure != null ? failure : loading == null ? "Getting ready" : loading.message();
        graphics.centeredText(font, font.plainSubstrByWidth(message, Math.max(60, width - 24)), width / 2, center - 9, failure == null ? 0xFFADB9CA : 0xFFFF9999);
        int left = width / 2 - 150;
        graphics.fill(left, center + 15, left + 300, center + 19, 0xFF263242);
        float progress = progress();
        if (progress > 0) graphics.fill(left, center + 15, left + (int)(300 * progress), center + 19, 0xFF7EE6CD);
        int pulse = (int)((System.nanoTime() / 8_000_000) % 276);
        if (failure == null && progress == 0) graphics.fill(left + pulse, center + 15, left + pulse + 24, center + 19, 0xFFBAFFEB);
        long elapsed = (System.nanoTime() - started) / 1_000_000_000L;
        String timing = Math.round(progress * 100) + "% · " + elapsed + "s elapsed";
        if (progress >= .15f && progress < 1 && elapsed > 2)
            timing += " · About " + Math.max(1, Math.round(elapsed * (1 - progress) / progress)) + "s remaining";
        graphics.centeredText(font, Component.literal(timing), width / 2, center + 25, 0xFFADB9CA);
        graphics.centeredText(font, Component.literal(joining ? "Your world will open when shaders are ready." : "Keeping your server connection active."), width / 2, center + 40, 0xFF8898AC);
        graphics.centeredText(font, Component.literal("Cancel turns shaders off and continues immediately."), width / 2, center + 53, 0xFF8898AC);
        super.extractRenderState(graphics, x, y, delta);
    }
}
