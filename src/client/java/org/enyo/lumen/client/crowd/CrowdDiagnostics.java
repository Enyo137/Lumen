package org.enyo.lumen.client.crowd;

import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CrowdDiagnostics {
    private static final Logger LOG = LoggerFactory.getLogger("lumen");
    public static volatile boolean on;
    private static final Map<String, int[]> BLOCKERS = new HashMap<>();
    private static long windowStart;
    private static int frames;
    private static long full, updated, replayed, frozen, skipped, invalid;
    private static double workMs, maxMs;

    static void blocker(String what) {
        BLOCKERS.computeIfAbsent(what, k -> new int[1])[0]++;
    }

    public static void rejectedModel(net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> s) {
        if (CrowdLod.ownerOfModel(s) == null) return;
        blocker("model " + s.model().getClass().getSimpleName() + " / " + s.renderType()
                + (s.sprite() != null ? " (sprite)" : "") + (s.sheetedDecalPose() != null ? " (decal)" : ""));
    }

    public static void rejectedItem(net.minecraft.client.renderer.feature.ItemFeatureRenderer.Submit s) {
        if (CrowdLod.ownerOfItem(s) == null) return;
        blocker("item " + s.displayContext() + " / foil " + s.foilType() + " / outline " + (s.outlineColor() != 0));
    }

    static void invalidSnapshot() { invalid++; }

    static void frame(double ms) {
        long now = System.nanoTime();
        if (windowStart == 0) windowStart = now;
        frames++;
        workMs += ms;
        maxMs = Math.max(maxMs, ms);
        full += CrowdLod.fullLastFrame; updated += CrowdLod.updatedLastFrame; replayed += CrowdLod.replayedLastFrame;
        frozen += CrowdLod.frozenLastFrame; skipped += CrowdLod.skippedLastFrame;
        if (now - windowStart < 1_000_000_000L) return;
        StringBuilder top = new StringBuilder();
        BLOCKERS.entrySet().stream().sorted((a, b) -> b.getValue()[0] - a.getValue()[0]).limit(8)
                .forEach(e -> top.append("\n    ").append(e.getValue()[0] / frames).append("/frame ").append(e.getKey()));
        LOG.info("[lumen_crowd_stats] {} frames, work avg {} ms max {} ms, level {}, target {} FPS, crowd {}; per frame: full {}, updated {}, replayed {}, frozen {}, not drawn {}, updates that couldn't be replayed {}; instances {}{}",
                frames, String.format("%.1f", workMs / frames), String.format("%.1f", maxMs), CrowdBudget.level, CrowdBudget.targetFps, CrowdLod.crowded(),
                full / frames, updated / frames, replayed / frames, frozen / frames, skipped / frames, invalid / frames,
                InstancedPlayers.instancesLastFrame, top.length() == 0 ? "" : "\n  kept on the slow path by:" + top);
        BLOCKERS.clear();
        windowStart = now; frames = 0; full = updated = replayed = frozen = skipped = invalid = 0; workMs = maxMs = 0;
    }

    private CrowdDiagnostics() {}
}
