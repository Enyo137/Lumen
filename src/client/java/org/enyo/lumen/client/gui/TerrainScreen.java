package org.enyo.lumen.client.gui;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.TerrainOptions;

/** Lumen settings: terrain drawing optimisations (with Sodium, no shader pack). Saved, and live from the next frame. */
public final class TerrainScreen extends LumenScreen {
    public TerrainScreen(Screen parent) { super(parent, "Terrain"); }

    @Override protected void init() {
        int left = width / 2 - 150;
        button("Done", left, height - 27, 300, this::onClose);
        var m = manager();
        if (m == null) { message = "Lumen could not initialize. Check the game log."; failed = true; return; }
        boolean budget = m.flag(LumenShaderManager.TERRAIN_UPLOAD_BUDGET);
        toggle("Spread chunk uploads", budget, TerrainOptions.UPLOAD_BUDGET_FORCED_OFF, left, 55,
                "Budgets predicted terrain upload time to 0.5-2 ms per frame instead of at least 10 ms. Actual uploads can take longer, "
                        + "so loading terrain causes fewer frame spikes. Same terrain, but far chunks can take a little longer "
                        + "to appear. Needs Sodium; off while a Lumen shader pack is active.",
                () -> m.setTuning(LumenShaderManager.TERRAIN_UPLOAD_BUDGET, !budget));
        boolean lists = m.flag(LumenShaderManager.TERRAIN_DRAW_LISTS);
        toggle("Faster terrain draw lists", lists, TerrainOptions.DRAW_LISTS_FORCED_OFF, left, 81,
                "Remembers which terrain regions have anything to draw while Sodium prepares the frame, so empty "
                        + "regions are skipped. Same terrain; helps most at high render distances. Needs Sodium; "
                        + "off while a Lumen shader pack is active.",
                () -> m.setTuning(LumenShaderManager.TERRAIN_DRAW_LISTS, !lists));
        boolean occlusion = TerrainOptions.OCCLUSION;
        Button occlusionButton = button("Terrain occlusion: " + (occlusion ? "ON" : "OFF"), left, 107, 300,
                () -> perform(() -> m.setTuning(LumenShaderManager.TERRAIN_OCCLUSION, !occlusion)));
        boolean launchOverride = System.getProperty("lumen.terrain.occlusion") != null;
        occlusionButton.active = !launchOverride;
        occlusionButton.setTooltip(Tooltip.create(Component.literal(
                "Experimental: counts solid terrain batches hidden behind terrain while the camera is still. "
                + "Needs Sodium and Vulkan with shaders off. Add -Dlumen.terrain.occlusionSkip=true to test draw skipping."
                + (launchOverride ? " Remove -Dlumen.terrain.occlusion from Java arguments to control it here." : " Changes apply immediately."))));
        if (m.supportsVCacheAffinity()) {
            boolean requested = m.vCacheAffinityRequested();
            String mode = requested ? (m.vCacheAffinityEnabled() ? "V-Cache pinning on" : "V-Cache pinning unavailable")
                    : "System managed";
            var cpuCores = button("CPU cores: " + mode, left, 133, 300,
                    () -> perform(() -> m.setVCacheAffinity(!requested)));
            cpuCores.setTooltip(Tooltip.create(Component.literal(
                    "Limit Minecraft to the allowed logical CPUs on the CCD with the larger L3 cache. "
                    + "Applies to the whole game, including the integrated server. "
                    + "Turning it off restores the previous affinity if Minecraft still uses the mask set here.")));
        }
        if (message.isBlank()) message = "Changes apply immediately. Hover an option for details.";
    }

    private void toggle(String label, boolean on, boolean forcedOff, int x, int y, String help, Action action) {
        Button button = button(label + ": " + (forcedOff ? "OFF (launch option)" : on ? "ON" : "OFF"), x, y, 300, () -> perform(action));
        button.active = !forcedOff;
        button.setTooltip(Tooltip.create(Component.literal(forcedOff ? help + "\n\nTurned off by a -Dlumen.terrain... Java argument." : help)));
    }
}
