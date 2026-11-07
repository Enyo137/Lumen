package org.enyo.lumen.client.render;

import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SodiumTerrainBoundsTest {
    @Test void boundsEncloseEverySectionIncludingItsFarFace() {
        assertEquals(128,SodiumTerrainBounds.WIDTH_BLOCKS);
        assertEquals(64,SodiumTerrainBounds.HEIGHT_BLOCKS);
        assertEquals(128,SodiumTerrainBounds.LENGTH_BLOCKS);
        for(int x=0;x<RenderRegion.REGION_WIDTH;x++)
            for(int y=0;y<RenderRegion.REGION_HEIGHT;y++)
                for(int z=0;z<RenderRegion.REGION_LENGTH;z++) {
                    assertTrue((x+1)*16<=SodiumTerrainBounds.WIDTH_BLOCKS);
                    assertTrue((y+1)*16<=SodiumTerrainBounds.HEIGHT_BLOCKS);
                    assertTrue((z+1)*16<=SodiumTerrainBounds.LENGTH_BLOCKS);
                }
    }
}
