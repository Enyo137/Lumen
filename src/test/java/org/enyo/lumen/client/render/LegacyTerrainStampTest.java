package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegacyTerrainStampTest {
    @Test void nestedPrimitiveScopesRestoreAndWorkersStayIsolated() throws Exception {
        int initial=LegacyTerrainStamp.state();
        try {
            LegacyTerrainStamp.restore(42);
            int outer=LegacyTerrainStamp.state();
            LegacyTerrainStamp.restore(65535);
            assertEquals(65535,LegacyTerrainStamp.state());
            LegacyTerrainStamp.restore(outer);
            assertEquals(42,LegacyTerrainStamp.state());
            var worker=java.util.concurrent.Executors.newSingleThreadExecutor();
            try {
                assertEquals(0,worker.submit(LegacyTerrainStamp::state).get());
                worker.submit(()->LegacyTerrainStamp.restore(99)).get();
                assertEquals(99,worker.submit(LegacyTerrainStamp::state).get());
                assertEquals(42,LegacyTerrainStamp.state());
            } finally {worker.close();}
        } finally {LegacyTerrainStamp.restore(initial);}
    }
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
