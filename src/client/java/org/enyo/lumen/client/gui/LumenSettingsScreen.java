package org.enyo.lumen.client.gui;

import net.minecraft.client.gui.screens.Screen;

/** Lumen's settings hub (Mod Menu's config button): every settings page in one place. */
public final class LumenSettingsScreen extends LumenScreen {
    public LumenSettingsScreen(Screen parent) { super(parent, "Lumen Settings"); }

    @Override protected void init() {
        int left = width / 2 - 150;
        button("Shader Packs...", left, 55, 300, () -> minecraft.gui.setScreen(LumenGui.shaderPacks(this)));
        button("Player Rendering...", left, 81, 300, () -> minecraft.gui.setScreen(new PlayerRenderingScreen(this)));
        button("Terrain...", left, 107, 300, () -> minecraft.gui.setScreen(new TerrainScreen(this)));
        button("Vegetation...", left, 133, 300, () -> minecraft.gui.setScreen(new VegetationScreen(this)));
        button("Particles...", left, 159, 300, () -> minecraft.gui.setScreen(new ParticleSettingsScreen(this)));
        button("Done", left, height - 27, 300, this::onClose);
        if (message.isBlank()) message = "Settings are saved to config/lumen.properties.";
    }
}
