package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TerrainUploadBudgetTest {
    @Test void slowFramesCannotCauseUploadBudgetFeedback() {
        assertEquals(500_000,TerrainUploadBudget.nanos(1_000_000));
        assertEquals(1_000_000,TerrainUploadBudget.nanos(8_000_000));
        assertEquals(2_000_000,TerrainUploadBudget.nanos(16_000_000));
        assertEquals(2_000_000,TerrainUploadBudget.nanos(100_000_000));
        assertEquals(2_000_000,TerrainUploadBudget.nanos(Long.MAX_VALUE));
        assertEquals(500_000,TerrainUploadBudget.nanos(0));
    }
}
