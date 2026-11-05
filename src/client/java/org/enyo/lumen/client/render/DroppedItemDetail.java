package org.enyo.lumen.client.render;

/** Visual copies only: never changes the stack or the item's simulation. */
public final class DroppedItemDetail {
    public static boolean enabled = !Boolean.getBoolean("lumen.disableDroppedItemLod");
    public static final boolean MEASURE = Boolean.getBoolean("lumen.droppedItemSmokeTest");
    public static long submissions, originalCopies, renderedCopies, submitNanos;

    private DroppedItemDetail() {}

    public static int copies(int original, double distanceSquared, boolean outlined) {
        if (!enabled || outlined || original <= 1) return original;
        if (distanceSquared >= 12 * 12) return 1;
        if (distanceSquared >= 8 * 8) return Math.min(original, 2);
        return original;
    }

    public static void resetMeasurements() {
        submissions = originalCopies = renderedCopies = submitNanos = 0;
    }
}
