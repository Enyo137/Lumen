package org.enyo.lumen.client.crowd;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CrowdBudgetTest {
    @AfterEach
    void reset() { CrowdBudget.reset(); CrowdBudget.targetFps = 60; }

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

        run(new double[]{30, 24, 19, 14, 12, 10, 9}, 3000, 0);
        assertEquals(3, CrowdBudget.level());
    }

    @Test
    void settlesInsteadOfFlickering() {

        int changes = run(new double[]{30, 20, 15, 11, 9, 8, 7}, 6000, 3000);
        assertEquals(2, CrowdBudget.level());
        assertEquals(0, changes);
    }

    @Test
    void probesDownRarelyWhenTheLowerLevelIsTooSlow() {

        int changes = run(new double[]{40, 30, 20, 11, 9, 8, 7}, 12000, 6000);
        assertTrue(CrowdBudget.level() >= 2);
        assertTrue(changes <= 12, "level changes in 6,000 frames: " + changes);
    }

    @Test
    void noCrowdResetsToLevelZero() {
        run(new double[]{40, 40, 40, 40, 40, 40, 40}, 500, 0);
        assertEquals(CrowdBudget.MAX_LEVEL, CrowdBudget.level());

        for (int i = 0; i < CrowdBudget.KEEP_FRAMES - 1; i++) CrowdBudget.update(40, false);
        assertEquals(CrowdBudget.MAX_LEVEL, CrowdBudget.level());
        CrowdBudget.update(40, false);
        assertEquals(0, CrowdBudget.level());
    }

    @Test
    void farOverBudgetClimbsQuickly() {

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
