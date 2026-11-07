package org.enyo.lumen.client.crowd;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CrowdBudgetTest {
    @AfterEach
    void reset() { CrowdBudget.reset(); CrowdBudget.targetFps = 60; }

    /** Runs the controller against a cost per level and returns how often the level changed in the last {@code tail} frames. */
    private static int run(double[] costMs, int frames, int tail) {
        int changes = 0, last = CrowdBudget.level();
        for (int i = 0; i < frames; i++) {
            CrowdBudget.update(costMs[CrowdBudget.level()], true);
            if (i >= frames - tail && CrowdBudget.level() != last) changes++;
            last = CrowdBudget.level();
        }
        return changes;
    }

    @Test
    void cheapCrowdStaysAtFullDetail() {
        run(new double[]{8, 7, 6, 5, 4, 3, 2}, 2000, 2000);
        assertEquals(0, CrowdBudget.level());
    }

    @Test
    void climbsToTheFirstLevelThatFits() {
        // 60 FPS = 16.7 ms: level 3 is the first under it.
        run(new double[]{30, 24, 19, 14, 12, 10, 9}, 3000, 0);
        assertEquals(3, CrowdBudget.level());
    }

    @Test
    void settlesInsteadOfFlickering() {
        // Level 2 fits (15 ms) but isn't below 85% of the target, so it must not keep trying level 1.
        int changes = run(new double[]{30, 20, 15, 11, 9, 8, 7}, 6000, 3000);
        assertEquals(2, CrowdBudget.level());
        assertEquals(0, changes);
    }

    @Test
    void probesDownRarelyWhenTheLowerLevelIsTooSlow() {
        // Level 3 is well under target (so it probes down), but level 2 is over it: each probe is undone,
        // and the hold before the next probe doubles, so changes over 6,000 frames stay few.
        int changes = run(new double[]{40, 30, 20, 11, 9, 8, 7}, 12000, 6000);
        assertTrue(CrowdBudget.level() >= 2);
        assertTrue(changes <= 12, "level changes in 6,000 frames: " + changes);
    }

    @Test
    void noCrowdResetsToLevelZero() {
        run(new double[]{40, 40, 40, 40, 40, 40, 40}, 500, 0);
        assertEquals(CrowdBudget.MAX_LEVEL, CrowdBudget.level());
        // A brief look away keeps the level; a long one resets it.
        for (int i = 0; i < CrowdBudget.KEEP_FRAMES - 1; i++) CrowdBudget.update(40, false);
        assertEquals(CrowdBudget.MAX_LEVEL, CrowdBudget.level());
        CrowdBudget.update(40, false);
        assertEquals(0, CrowdBudget.level());
    }

    @Test
    void farOverBudgetClimbsQuickly() {
        // 70 ms at a 60 FPS target: every level is still over budget, and the top must be reached within ~30 frames.
        int frames = 0;
        while (CrowdBudget.level() < CrowdBudget.MAX_LEVEL && frames < 1000) { CrowdBudget.update(70, true); frames++; }
        assertTrue(frames <= 30, "frames to reach the top level: " + frames);
    }

    @Test
    void oneHitchDoesNotJumpLevels() {
        run(new double[]{10, 10, 10, 10, 10, 10, 10}, 200, 0);
        CrowdBudget.update(500, true);
        for (int i = 0; i < 3; i++) CrowdBudget.update(10, true);
        assertEquals(0, CrowdBudget.level());
    }
}
