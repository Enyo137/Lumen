package org.enyo.lumen.client.render;

/**
 * Raises the "Max Framerate" slider from vanilla's 250 FPS to 500 FPS, so high
 * refresh-rate monitors (e.g. 320 Hz) can be matched exactly. The slider keeps
 * vanilla's 10 FPS steps; one step past the last number still means Unlimited.
 */
public final class FramerateCeiling {
    /** Vanilla's Options.UNLIMITED_FRAMERATE_CUTOFF (inlined by javac, so patched per use site). */
    public static final int VANILLA_UNLIMITED = 260;
    /** Highest numeric limit offered. */
    public static final int MAX_LIMIT = 500;
    /** Slider value that means "no limit". */
    public static final int UNLIMITED = MAX_LIMIT + 10;
    /** Vanilla stores the slider as value / 10. */
    public static final int SLIDER_STEPS = UNLIMITED / 10;

    private FramerateCeiling() { }
}
