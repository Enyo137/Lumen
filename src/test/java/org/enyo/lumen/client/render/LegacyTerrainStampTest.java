package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegacyTerrainStampTest {
    @Test void everySodiumStateSurvivesWithoutChangingCompressedPositionBits(){
        for(int stamp=1;stamp<=65535;stamp++){
            int decoded=0;
            for(int vertex=0;vertex<4;vertex++){
                int hi=LegacyTerrainStamp.positionHi(0x12345678,stamp,vertex),lo=LegacyTerrainStamp.positionLo(0x2abcdef0,stamp,vertex);
                assertEquals(0x12345678,hi&0x3fffffff);assertEquals(0x2abcdef0,lo&0x3fffffff);
                decoded|=((hi>>>30)|((lo>>>30)<<2))<<(vertex*4);
            }
            assertEquals(stamp,decoded);
        }
    }
    @Test void vanillaStampsPreserveFractionalBlockAndSkyLight(){
        for(int stamp=1;stamp<=65535;stamp++){
            int light=LegacyTerrainStamp.lightWord(0x00ec002c,stamp);
            assertEquals(0x00ec002c,light&0x00ff00ff);
            assertEquals(stamp,((light>>>8)&255)|((light>>>16)&65280));
        }
    }
}
