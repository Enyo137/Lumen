package org.enyo.lumen.client.dev;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/** Opt-in wall/queue/service measurements, including cache hits, on the real preparation pool. */
public final class TranslationTimings {
    private final long start=System.nanoTime();
    private final LongAdder queued=new LongAdder(),service=new LongAdder(),tasks=new LongAdder();
    private final AtomicInteger active=new AtomicInteger(),peak=new AtomicInteger();
    public long begin(long submitted){long now=System.nanoTime();queued.add(now-submitted);peak.accumulateAndGet(active.incrementAndGet(),Math::max);return now;}
    public void end(long began){service.add(System.nanoTime()-began);tasks.increment();active.decrementAndGet();}
    public void report(String pack,String dimension){org.enyo.lumen.client.LumenClient.LOGGER.info("LUMEN_TRANSLATION {} {}: tasks={}, wallMs={}, queueMs={}, workerMs={}, peak={}",pack,dimension,tasks.sum(),(System.nanoTime()-start)/1e6,queued.sum()/1e6,service.sum()/1e6,peak.get());}
}
