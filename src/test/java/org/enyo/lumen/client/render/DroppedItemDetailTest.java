package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DroppedItemDetailTest {
    @Test void distanceBoundariesAndExemptions() {
        boolean previous = DroppedItemDetail.enabled;
        try {
            DroppedItemDetail.enabled = true;
            assertEquals(5, DroppedItemDetail.copies(5, 63.99, false));
            assertEquals(2, DroppedItemDetail.copies(5, 64, false));
            assertEquals(2, DroppedItemDetail.copies(5, 143.99, false));
            assertEquals(1, DroppedItemDetail.copies(5, 144, false));
            assertEquals(5, DroppedItemDetail.copies(5, 4096, true));
            assertEquals(0, DroppedItemDetail.copies(0, 4096, false));
            assertEquals(1, DroppedItemDetail.copies(1, 4096, false));
            assertEquals(5, DroppedItemDetail.copies(5, Double.NaN, false));
            DroppedItemDetail.enabled = false;
            assertEquals(5, DroppedItemDetail.copies(5, 4096, false));
        } finally { DroppedItemDetail.enabled = previous; }
    }
}
