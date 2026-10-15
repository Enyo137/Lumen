package org.enyo.lumen.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShaderLoadingActivityTest {
    @Test void nestedLoadsKeepNetworkProtectionUntilAllScopesClose() {
        assertFalse(ShaderLoadingActivity.active());
        try (var outer = ShaderLoadingActivity.begin()) {
            assertTrue(ShaderLoadingActivity.active());
            var inner = ShaderLoadingActivity.begin();
            inner.close(); inner.close();
            assertTrue(ShaderLoadingActivity.active());
        }
        assertFalse(ShaderLoadingActivity.active());
    }
}
