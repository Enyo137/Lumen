package org.enyo.lumen.client;

/**
 * Vanilla only reads clicks and key presses (attack, use, pick block, hotbar, drop, swap hands,
 * inventory, chat, perspective...) in the client tick, so a press waits up to 50 ms for the next one.
 * With this on, a press is handled in the first frame after it arrives (InstantInputMixin), with the
 * crosshair target the player is looking at in that frame.
 *
 * Only presses move earlier: held-button repeats (mining progress, use-item repeat delay) and
 * movement stay on the tick, so nothing happens faster or more often than in vanilla. Packets keep
 * vanilla's order (an action still goes out before the next tick's movement packet); they just leave
 * sooner. lumen.properties instantInput=false or -Dlumen.input.tickAligned=true turns it off.
 */
public final class InstantInput {
    public static boolean enabled = true;
    /** A press arrived since the keybindings were last handled; set from GLFW callbacks on the render thread. */
    public static boolean pending;
    /** True while the frame-time pass runs handleKeybinds, so tick-only parts are skipped. */
    public static boolean inFramePass;

    private InstantInput() { }
}
