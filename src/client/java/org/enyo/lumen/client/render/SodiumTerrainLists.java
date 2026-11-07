package org.enyo.lumen.client.render;

import java.util.ArrayList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;

/**
 * Captures nonempty regions during Sodium's existing preparation traversal. Each pass retains
 * exactly that traversal's order (including reversed translucency). Reuse backing storage, never
 * membership across preparations: source iterables and visibility can mutate in place. Native
 * batches still prepare every frame so transient indirect-buffer ownership stays with Sodium.
 */
public final class SodiumTerrainLists {
    private static final class Pass implements ChunkRenderListIterable {
        final ArrayList<ChunkRenderList> lists=new ArrayList<>();
        @Override public java.util.Iterator<ChunkRenderList> iterator(boolean reverse){return lists.iterator();}
    }
    private final Pass[] passes={new Pass(),new Pass(),new Pass()};
    private ChunkRenderListIterable source;
    private long revision=-1;
    private boolean collecting,valid;
    public void begin(ChunkRenderListIterable source,boolean enabled) {
        if(!enabled){
            if(this.source!=null)for(var pass:passes)pass.lists.clear();
            valid=false;collecting=false;this.source=null;return;
        }
        collecting=true;
        this.source=source;
        if(collecting){valid=false;for(var pass:passes)pass.lists.clear();}
    }
    public void add(ChunkRenderList list,TerrainRenderPass pass) {
        if(collecting)passes[DefaultTerrainRenderPasses.getPassIndex(pass)].lists.add(list);
    }
    public void finish() {
        if(collecting){revision=ShadowBatchEpoch.revision();valid=true;collecting=false;}
    }
    public ChunkRenderListIterable forPass(ChunkRenderListIterable original,TerrainRenderPass pass) {
        return valid&&original==source&&revision==ShadowBatchEpoch.revision()
            ?passes[DefaultTerrainRenderPasses.getPassIndex(pass)]:original;
    }
}
