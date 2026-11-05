package org.enyo.lumen.client.gui;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.enyo.lumen.client.crowd.CrowdOptions;

/** Lumen settings: the crowd (many-player) rendering optimisations. Saved, and live from the next frame. */
public final class PlayerRenderingScreen extends LumenScreen {
    public PlayerRenderingScreen(Screen parent) { super(parent, "Player Rendering"); }

    @Override protected void init() {
        int left = width / 2 - 150;
        button("Done", left, height - 27, 300, this::onClose);
        var m = manager();
        if (m == null) { message = "Lumen could not initialize. Check the game log."; failed = true; return; }
        boolean instancing = m.playerInstancing(), glDedup = m.playerGlDedup(), cache = m.playerAttributeCache();

        toggle("Fast player rendering", instancing, CrowdOptions.INSTANCING_FORCED_OFF, left, 55,
                "Draws other players, their armour and held items in a few batched GPU draws instead of one draw per player. "
                        + "Looks the same as vanilla. Helps most with many players on screen. "
                        + "Trimmed armour and unusual items still draw the normal way.",
                () -> m.setPlayerRendering(!instancing, glDedup, cache));
        toggle("Skip repeated GPU state", glDedup, CrowdOptions.GL_DEDUP_FORCED_OFF, left, 81,
                "OpenGL only. Skips re-sending render state that is already set during a draw pass. No visual effect.",
                () -> m.setPlayerRendering(instancing, !glDedup, cache));
        toggle("Name tag attribute cache", cache, CrowdOptions.ATTRIBUTE_CACHE_FORCED_OFF, left, 107,
                "Remembers each player's attributes for name tags instead of looking them up every frame. No visual effect.",
                () -> m.setPlayerRendering(instancing, glDedup, !cache));
        boolean occlusion = m.playerNameTagOcclusion();
        toggle("Players hide name tags", occlusion, CrowdOptions.NAME_TAG_OCCLUSION_FORCED_OFF, left, 133,
                "A name tag behind a player is hidden by that player's body instead of showing through it. "
                        + "Tags still show through walls and blocks as in vanilla. Needs Fast player rendering, "
                        + "and only applies to players it draws (not with a shader pack).",
                () -> m.setPlayerNameTagOcclusion(!occlusion));

        if (message.isBlank()) message = "Changes apply immediately. Hover an option for details.";
    }

    private void toggle(String label, boolean on, boolean forcedOff, int x, int y, String help, Action action) {
        String state = forcedOff ? "OFF (launch option)" : on ? "ON" : "OFF";
        Button button = button(label + ": " + state, x, y, 300, () -> perform(action));
        button.active = !forcedOff;
        button.setTooltip(Tooltip.create(Component.literal(forcedOff
                ? help + "\n\nTurned off by a -Dlumen.crowd.disable... Java argument." : help)));
    }
}
