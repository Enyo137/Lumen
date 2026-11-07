package org.enyo.lumen.client.render;

import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;

/** Region dimensions are in sections; Sodium's *_M constants are index masks, not metres. */
public final class SodiumTerrainBounds {
    public static final int WIDTH_BLOCKS=RenderRegion.REGION_WIDTH*16;
    public static final int HEIGHT_BLOCKS=RenderRegion.REGION_HEIGHT*16;
    public static final int LENGTH_BLOCKS=RenderRegion.REGION_LENGTH*16;
    private SodiumTerrainBounds() {}
}
