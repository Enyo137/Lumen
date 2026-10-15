package org.enyo.lumen.client.render;

import java.util.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;

/** Dirty versions contain no world references and are bounded independently of GPU volumes. */
public final class WorldGeometryChanges {
    private static final Map<ClientLevel, Versions> worlds = new WeakHashMap<>();
    private static final java.util.concurrent.atomic.AtomicInteger watchers=new java.util.concurrent.atomic.AtomicInteger();
    static void watch(){watchers.incrementAndGet();}
    static void unwatch(){if(watchers.decrementAndGet()==0)worlds.clear();}
    public static boolean tracking(){return watchers.get()>0;}
    public static final class Versions {
        public long revision, generation;
        private final Map<Long,Long> sections=new HashMap<>();
        public long version(long key){return sections.getOrDefault(key,0L);}
        private void mark(long key){sections.put(key,++revision);}
    }
    private WorldGeometryChanges() { }
    public static Versions get(ClientLevel level){return worlds.computeIfAbsent(level,k->new Versions());}
    public static void section(ClientLevel level,int x,int y,int z){if(tracking())get(level).mark(SectionPos.asLong(x,y,z));}
    public static void chunk(ClientLevel level,int x,int z){if(tracking())for(int y=level.getMinY()>>4;y<=level.getMaxY()>>4;y++)section(level,x,y,z);}
}
