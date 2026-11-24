package org.enyo.lumen.client;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VCacheAffinityTest {
    private static final int MIB = 1024 * 1024;

    @Test void selectsTheLargerCacheRegardlessOfCpuNumbering() {
        var frequency = new VCacheAffinity.Cache(32 * MIB, 0, 0x00ff);
        var vCache = new VCacheAffinity.Cache(96 * MIB, 0, 0xff00);
        assertEquals(0xff00, VCacheAffinity.selectMask(List.of(frequency, vCache)));
        assertEquals(0xff00, VCacheAffinity.selectMask(List.of(vCache, frequency)));
        assertEquals(0, VCacheAffinity.selectMask(List.of(vCache)));
        assertEquals(0, VCacheAffinity.selectMask(List.of(frequency, new VCacheAffinity.Cache(32 * MIB, 0, 0xff00))));
        assertEquals(0, VCacheAffinity.selectMask(List.of(frequency, new VCacheAffinity.Cache(96 * MIB, 1, 0xff00))));
        assertEquals(0, VCacheAffinity.selectMask(List.of(frequency, new VCacheAffinity.Cache(96 * MIB, 0, 0x00f0))));
    }

    @Test void narrowsAndRestoresOnlyTheOriginalAllowedCores() throws IOException {
        var backend = new FakeAffinity(0x37ff);
        var affinity = new VCacheAffinity(() -> backend);
        affinity.setEnabled(true);
        assertTrue(affinity.enabled());
        assertEquals(0x3700, backend.mask);
        affinity.setEnabled(false);
        assertFalse(affinity.enabled());
        assertEquals(0x37ff, backend.mask);
    }

    @Test void keepsExternalAffinityChangesAndRejectsAnEmptyIntersection() throws IOException {
        var backend = new FakeAffinity(0xffff);
        var affinity = new VCacheAffinity(() -> backend);
        affinity.setEnabled(true);
        backend.mask = 0x007f;
        affinity.setEnabled(false);
        assertEquals(0x007f, backend.mask);
        assertThrows(IOException.class, () -> affinity.setEnabled(true));
        assertFalse(affinity.enabled());
        assertEquals(0x007f, backend.mask);
    }

    private static final class FakeAffinity implements VCacheAffinity.Backend {
        long mask;

        FakeAffinity(long mask) { this.mask = mask; }
        @Override public long vCacheMask() { return 0xff00; }
        @Override public long read() { return mask; }
        @Override public void write(long mask) { this.mask = mask; }
    }
}
