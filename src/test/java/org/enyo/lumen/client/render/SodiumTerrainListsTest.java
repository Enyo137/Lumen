package org.enyo.lumen.client.render;

import java.util.List;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SodiumTerrainListsTest {
    @Test void orderReuseAndInvalidationPreserveNativeOwnership() {
        var a=new ChunkRenderList(null);var b=new ChunkRenderList(null);
        ChunkRenderListIterable original=reverse->(reverse?List.of(b,a):List.of(a,b)).iterator();
        var cache=new SodiumTerrainLists();
        cache.begin(original,true);
        cache.add(a,DefaultTerrainRenderPasses.SOLID);
        cache.add(b,DefaultTerrainRenderPasses.TRANSLUCENT);
        cache.add(a,DefaultTerrainRenderPasses.TRANSLUCENT);
        cache.finish();
        var solid=cache.forPass(original,DefaultTerrainRenderPasses.SOLID);
        assertSame(a,solid.iterator(false).next());
        var translucent=cache.forPass(original,DefaultTerrainRenderPasses.TRANSLUCENT).iterator(true);
        assertSame(b,translucent.next());assertSame(a,translucent.next());assertFalse(translucent.hasNext());
        assertFalse(cache.forPass(original,DefaultTerrainRenderPasses.CUTOUT).iterator(false).hasNext());
        cache.begin(original,true);cache.add(b,DefaultTerrainRenderPasses.SOLID);cache.finish();
        assertSame(solid,cache.forPass(original,DefaultTerrainRenderPasses.SOLID));
        var reused=solid.iterator(false);assertSame(b,reused.next());assertFalse(reused.hasNext());
        ShadowBatchEpoch.invalidate();assertSame(original,cache.forPass(original,DefaultTerrainRenderPasses.SOLID));
        cache.begin(original,true);cache.add(b,DefaultTerrainRenderPasses.SOLID);cache.finish();
        assertSame(b,cache.forPass(original,DefaultTerrainRenderPasses.SOLID).iterator(false).next());
        cache.begin(original,false);cache.finish();assertSame(original,cache.forPass(original,DefaultTerrainRenderPasses.SOLID));
    }
    @Test void mutableSourceAndEmptyPassNeverRetainPreviousMembership() {
        var a=new ChunkRenderList(null);var b=new ChunkRenderList(null);
        var contents=new java.util.ArrayList<>(List.of(a));
        ChunkRenderListIterable original=reverse->contents.iterator();
        var cache=new SodiumTerrainLists();
        cache.begin(original,true);cache.add(a,DefaultTerrainRenderPasses.SOLID);cache.finish();
        contents.clear();contents.add(b); // Same iterable and invalidation epoch, new visible region.
        cache.begin(original,true);
        assertSame(original,cache.forPass(original,DefaultTerrainRenderPasses.SOLID));
        cache.add(b,DefaultTerrainRenderPasses.SOLID);cache.finish();
        var visible=cache.forPass(original,DefaultTerrainRenderPasses.SOLID).iterator(false);
        assertSame(b,visible.next());assertFalse(visible.hasNext());
        cache.begin(original,true);cache.finish();
        assertFalse(cache.forPass(original,DefaultTerrainRenderPasses.SOLID).iterator(false).hasNext());
    }
}
