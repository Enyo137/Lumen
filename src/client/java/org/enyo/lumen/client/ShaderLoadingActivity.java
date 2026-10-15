package org.enyo.lumen.client;

import java.util.concurrent.atomic.AtomicInteger;

/** Network threads may read this without touching screens, worlds or GPU state. */
public final class ShaderLoadingActivity implements AutoCloseable {
    private static final AtomicInteger LOADS = new AtomicInteger();
    private boolean closed;
    private ShaderLoadingActivity() { LOADS.incrementAndGet(); }
    public static ShaderLoadingActivity begin() { return new ShaderLoadingActivity(); }
    public static boolean active() { return LOADS.get() > 0; }
    @Override public void close() { if (!closed) { closed = true; LOADS.decrementAndGet(); } }
}
