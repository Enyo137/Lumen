package org.enyo.lumen.client.render;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Reload diagnostics, never queried or updated per frame. */
public final class VegetationDiagnostics {
    private VegetationDiagnostics() {}
    public static final AtomicInteger oxeyeMips=new AtomicInteger();
    public static final AtomicLong mipNanos=new AtomicLong();
    /** In-place plant mip switches (VegetationAtlasSwap), each one a full resource reload avoided. */
    public static final AtomicInteger atlasSwaps=new AtomicInteger();
    public static final java.util.Set<Integer> oxeyeMaterials=java.util.concurrent.ConcurrentHashMap.newKeySet();
}
