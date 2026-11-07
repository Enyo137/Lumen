package org.enyo.lumen.client.gui;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.crowd.CrowdOptions;

/** Lumen settings: the crowd (many-player) rendering optimisations. Saved, and live from the next frame. */
public final class PlayerRenderingScreen extends LumenScreen {
    private static final int[] TARGET_FPS = {30, 45, 60, 75, 90, 120, 144, 165, 240, 0};
    private static final int[] THRESHOLDS = {50, 100, 200, 300, 500, 1000};
    private static final int[] TAG_DISTANCES = {0, 8, 16, 24, 32, 48, 64};

    public PlayerRenderingScreen(Screen parent) { super(parent, "Player Rendering"); }

    @Override protected void init() {
        button("Done", width / 2 - 150, height - 27, 300, this::onClose);
        var m = manager();
        if (m == null) { message = "Lumen could not initialize. Check the game log."; failed = true; return; }
        boolean instancing = m.playerInstancing(), glDedup = m.playerGlDedup(), cache = m.playerAttributeCache();
        // One column when fourteen rows fit above Done, otherwise two narrower columns.
        boolean wide = 40 + 14 * 24 > height - 34;
        int colW = wide ? Math.min(300, (width - 30) / 2) : 300, x0 = wide ? width / 2 - colW - 5 : width / 2 - 150, x1 = wide ? width / 2 + 5 : x0;
        int top = 40, step = 24, rows = wide ? 7 : 14;
        int[] slot = {0};
        java.util.function.IntUnaryOperator xs = i -> i < rows ? x0 : x1;
        java.util.function.IntUnaryOperator ys = i -> top + (i % rows) * step;

        int i = slot[0]++;
        toggle("Fast player rendering", instancing, CrowdOptions.INSTANCING_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Draws other players, their armour and held items in a few batched GPU draws instead of one draw per player. "
                        + "Looks the same as vanilla. Helps most with many players on screen. "
                        + "Trimmed armour and unusual items still draw the normal way.",
                () -> m.setPlayerRendering(!instancing, glDedup, cache));
        i = slot[0]++;
        boolean trims = m.flag(LumenShaderManager.TRIMS);
        toggle("Fast armour trims", trims, CrowdOptions.TRIMS_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Draws armour trims and the enchantment shine on trimmed armour in the same batched GPU draws as the "
                        + "armour. Looks the same as vanilla. Without it, a player with any trimmed piece draws all its "
                        + "armour the slow way and can't use Crowd detail reduction. Needs Fast player rendering.",
                () -> m.setTuning(LumenShaderManager.TRIMS, !trims));
        i = slot[0]++;
        boolean capes = m.flag(LumenShaderManager.CAPES);
        toggle("Fast capes", capes, CrowdOptions.CAPES_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Draws player capes in the same batched GPU draws as the players. Looks the same as vanilla. Without "
                        + "it, a player with a cape draws it the slow way and can't use Crowd detail reduction. Needs Fast player rendering.",
                () -> m.setTuning(LumenShaderManager.CAPES, !capes));
        i = slot[0]++;
        boolean shields = m.flag(LumenShaderManager.SHIELDS);
        toggle("Fast shields", shields, CrowdOptions.SHIELDS_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Draws held shields, their banner patterns and enchantment shine in the same batched GPU draws as the "
                        + "players. Looks the same as vanilla. Without it, a player holding a shield draws it the slow way and "
                        + "can't use Crowd detail reduction. Needs Fast player rendering.",
                () -> m.setTuning(LumenShaderManager.SHIELDS, !shields));
        i = slot[0]++;
        boolean lod = m.playerCrowdLod();
        toggle("Crowd detail reduction", lod, CrowdOptions.LOD_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Only with more than " + CrowdOptions.LOD_THRESHOLD + " other players in view. Players near you stay fully "
                        + "detailed. Farther ones keep moving smoothly but update their arms and legs less often, and show no "
                        + "shadow, and show their name tag only within the Crowd name tags distance. How much is reduced follows Crowd target FPS. Needs Fast player rendering.",
                () -> m.setPlayerCrowdLod(!lod));
        i = slot[0]++;
        int fps = m.crowdTargetFps();
        Button target = button("Crowd target FPS: " + (fps == 0 ? "OFF (fixed detail)" : fps), xs.applyAsInt(i), ys.applyAsInt(i), colW,
                () -> perform(() -> m.setTuning(LumenShaderManager.CROWD_TARGET_FPS, next(TARGET_FPS, fps))));
        target.setTooltip(Tooltip.create(Component.literal("With Crowd detail reduction on and a crowd in view, Lumen lowers "
                + "detail on distant players only as far as needed to hold this frame rate, and raises it again when there's "
                + "time to spare. Higher = smoother but less detail on far players. OFF uses one fixed level.")));
        target.active = System.getProperty("lumen.crowd.targetFps") == null;
        i = slot[0]++;
        int threshold = m.crowdThreshold();
        Button crowd = button("Crowd size: " + threshold + "+ players", xs.applyAsInt(i), ys.applyAsInt(i), colW,
                () -> perform(() -> m.setTuning(LumenShaderManager.CROWD_THRESHOLD, next(THRESHOLDS, threshold))));
        crowd.setTooltip(Tooltip.create(Component.literal("Detail reduction and hidden-player skipping only start with more "
                + "than this many other players in view. Below it, players look exactly like vanilla.")));
        crowd.active = System.getProperty("lumen.crowd.lodThreshold") == null;
        i = slot[0]++;
        int tagDistance = m.crowdTagDistance();
        Button tagButton = button("Crowd name tags: " + (tagDistance == 0 ? "OFF" : "within " + tagDistance + " blocks"), xs.applyAsInt(i), ys.applyAsInt(i), colW,
                () -> perform(() -> m.setTuning(LumenShaderManager.CROWD_TAGS, next(TAG_DISTANCES, tagDistance))));
        tagButton.setTooltip(Tooltip.create(Component.literal("In a crowd, players with reduced detail show their name tag only within "
                + "this distance. Fewer tags is faster. Players near you that are drawn in full always show vanilla's tags.")));
        tagButton.active = System.getProperty("lumen.crowd.tagDistance") == null;
        i = slot[0]++;
        boolean hidden = m.playerCrowdOcclusion();
        toggle("Skip hidden players in crowds", hidden, CrowdOptions.OCCLUSION_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Only in a crowd (see Crowd size). Players completely hidden behind other players' bodies update their "
                        + "animation only every few frames, and far ones deep in the crowd are not drawn at all. Hidden "
                        + "players show no name tag. Players within 8 blocks are never affected. Needs Fast player rendering.",
                () -> m.setPlayerCrowdOcclusion(!hidden));
        i = slot[0]++;
        boolean tags = m.playerNameTagOcclusion();
        toggle("Players hide name tags", tags, CrowdOptions.NAME_TAG_OCCLUSION_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "A name tag behind a player is hidden by that player's body instead of showing through it. "
                        + "Tags still show through walls and blocks as in vanilla. Needs Fast player rendering, "
                        + "and only applies to players it draws (not with a shader pack).",
                () -> m.setPlayerNameTagOcclusion(!tags));
        i = slot[0]++;
        boolean poses = m.flag(LumenShaderManager.PARALLEL_POSES);
        toggle("Pose players on all CPU cores", poses, CrowdOptions.PARALLEL_POSES_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Works out player animations on worker threads instead of only the render thread. Same result. "
                        + "Turn off only if another mod's player animations misbehave. Needs Fast player rendering.",
                () -> m.setTuning(LumenShaderManager.PARALLEL_POSES, !poses));
        i = slot[0]++;
        boolean ticks = m.flag(LumenShaderManager.TICK_SHORTCUTS);
        toggle("Faster player ticks", ticks, CrowdOptions.TICK_SHORTCUTS_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Cheaper checks in every other player's tick with the same results. No visual effect.",
                () -> m.setTuning(LumenShaderManager.TICK_SHORTCUTS, !ticks));
        i = slot[0]++;
        toggle("Skip repeated GPU state", glDedup, CrowdOptions.GL_DEDUP_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "OpenGL only. Skips re-sending render state that is already set during a draw pass. No visual effect.",
                () -> m.setPlayerRendering(instancing, !glDedup, cache));
        i = slot[0]++;
        toggle("Name tag attribute cache", cache, CrowdOptions.ATTRIBUTE_CACHE_FORCED_OFF, xs.applyAsInt(i), ys.applyAsInt(i), colW,
                "Remembers each player's attributes for name tags instead of looking them up every frame. No visual effect.",
                () -> m.setPlayerRendering(instancing, glDedup, !cache));

        if (message.isBlank()) message = "Changes apply immediately. Hover an option for details.";
    }

    private static int next(int[] values, int current) {
        for (int k = 0; k < values.length; k++) if (values[k] == current) return values[(k + 1) % values.length];
        return values[0];
    }

    private void toggle(String label, boolean on, boolean forcedOff, int x, int y, int w, String help, Action action) {
        String state = forcedOff ? "OFF (launch option)" : on ? "ON" : "OFF";
        Button button = button(label + ": " + state, x, y, w, () -> perform(action));
        button.active = !forcedOff;
        button.setTooltip(Tooltip.create(Component.literal(forcedOff
                ? help + "\n\nTurned off by a -Dlumen... Java argument." : help)));
    }
}
