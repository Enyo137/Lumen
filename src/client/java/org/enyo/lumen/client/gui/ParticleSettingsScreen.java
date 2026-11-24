package org.enyo.lumen.client.gui;

import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.enyo.lumen.client.render.ParticleOptions;

final class ParticleSettingsScreen extends LumenScreen {
    private static final int[] DISTANCES = {32, 48, 64, 96, 128, 192, ParticleOptions.MAX_DISTANCE};

    ParticleSettingsScreen(Screen parent) { super(parent, "Particles"); }

    @Override protected void init() {
        int left = width / 2 - 150;
        int distance = ParticleOptions.distance();
        var limit = button("Quad particle distance: " + (distance == 0 ? "Unlimited" : distance + " blocks"),
                left, 55, 300, () -> perform(() -> manager().setTuning(ParticleOptions.DISTANCE_SETTING, nextDistance(distance))));
        limit.active = manager() != null;
        limit.setTooltip(Tooltip.create(Component.literal("Limits how far from the camera quad particles can render. Changes apply immediately.")));
        button("Done", left, height - 27, 300, this::onClose);
    }

    private static int nextDistance(int current) {
        for (int distance : DISTANCES) if (distance > current) return distance;
        return 0;
    }
}
