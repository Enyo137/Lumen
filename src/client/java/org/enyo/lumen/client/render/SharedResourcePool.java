package org.enyo.lumen.client.render;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Render-thread resource ownership: the final lease disposes the allocation. */
public final class SharedResourcePool<K,V> {
    private final Map<K,Entry> entries=new HashMap<>();
    private final Consumer<V> disposer;
    public SharedResourcePool(Consumer<V> disposer){this.disposer=disposer;}
    public Lease acquire(K key,Supplier<V> factory){
        Entry entry=entries.get(key);
        if(entry==null){entry=new Entry(factory.get());entries.put(key,entry);}
        entry.references++;
        return new Lease(key,entry);
    }
    public int size(){return entries.size();}
    private final class Entry {
        final V value; int references;
        Entry(V value){this.value=value;}
    }
    public final class Lease implements AutoCloseable {
        private final K key; private Entry entry;
        private Lease(K key,Entry entry){this.key=key;this.entry=entry;}
        public V value(){if(entry==null)throw new IllegalStateException("Released resource");return entry.value;}
        @Override public void close(){
            if(entry==null)return;
            Entry released=entry;entry=null;
            if(--released.references==0){entries.remove(key,released);disposer.accept(released.value);}
        }
    }
}
