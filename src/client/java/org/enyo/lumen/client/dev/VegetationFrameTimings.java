package org.enyo.lumen.client.dev;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import org.enyo.lumen.client.LumenClient;

/** Diagnostic render-thread allocations and CPU wall durations, not GPU timestamp queries. */
public final class VegetationFrameTimings {
    private static final boolean ACTIVE=Boolean.getBoolean("lumen.vegetationSmokeTest");
    private static final com.sun.management.ThreadMXBean ALLOC=ACTIVE?(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean():null;
    private static final long[] intervals=ACTIVE?new long[262144]:null,durations=ACTIVE?new long[262144]:null;
    private static String phase;
    private static int count;
    private static long start,previous,allocatedStart,allocated,phaseStart,phaseAllocated,shadowStart,mipsStart,copiesStart;
    private VegetationFrameTimings() {}
    public static void begin(){if(ACTIVE&&phase!=null){allocatedStart=ALLOC.getCurrentThreadAllocatedBytes();start=System.nanoTime();}}
    public static void end(){
        if(!ACTIVE||phase==null)return;
        long now=System.nanoTime(),bytes=ALLOC.getCurrentThreadAllocatedBytes()-allocatedStart;
        if(previous!=0){if(count==intervals.length)throw new AssertionError("Timing sample capacity exceeded");intervals[count]=start-previous;durations[count++]=now-start;allocated+=bytes;}previous=start;
    }
    public static void reset(String label){
        net.minecraft.client.Minecraft.getInstance().getFramerateLimitTracker().onInputReceived();
        if(!ALLOC.isThreadAllocatedMemorySupported())throw new AssertionError("Thread allocation accounting unavailable");
        ALLOC.setThreadAllocatedMemoryEnabled(true);
        phase=label;previous=0;count=0;allocated=0;phaseStart=System.nanoTime();phaseAllocated=ALLOC.getCurrentThreadAllocatedBytes();
        shadowStart=RenderPerformanceProbe.shadowPreparations;mipsStart=RenderPerformanceProbe.mipChains;copiesStart=RenderPerformanceProbe.preservationBytes;
    }
    public static void report(){
        long totalBytes=ALLOC.getCurrentThreadAllocatedBytes()-phaseAllocated,elapsed=System.nanoTime()-phaseStart;
        if(count<10)throw new AssertionError("Insufficient vegetation frame samples: "+count);
        double interval=0,cpu=0;for(int i=0;i<count;i++){interval+=intervals[i];cpu+=durations[i];}
        Arrays.sort(intervals,0,count);Arrays.sort(durations,0,count);
        int tailCount=Math.max(1,(int)Math.ceil(count*.005));
        double tail=0;for(int i=count-tailCount;i<count;i++)tail+=intervals[i];
        LumenClient.LOGGER.info("LUMEN_BENCHMARK {}: samples={}, averageFps={}, low0.5Fps={}, p99.5Ms={}, tailSamples={}, elapsedSeconds={}",phase,count,1e9/(interval/count),1e9/(tail/tailCount),intervals[Math.min(count-1,(int)Math.ceil(count*.995)-1)]/1e6,tailCount,elapsed/1e9);
        LumenClient.LOGGER.info("VEGETATION_TIMING {}: n={}, mean interval={} ms, CPU render={} ms, p95 interval={} ms, p95 CPU={} ms, renderBytes/frame={}, threadMiB/s={}, shadowPrepares={}, mipChains={}, preservationBytes={}",phase,count,interval/count/1e6,cpu/count/1e6,intervals[(int)(count*.95)]/1e6,durations[(int)(count*.95)]/1e6,(double)allocated/count,totalBytes/(elapsed/1e9)/1048576,RenderPerformanceProbe.shadowPreparations-shadowStart,RenderPerformanceProbe.mipChains-mipsStart,RenderPerformanceProbe.preservationBytes-copiesStart);
        phase=null;
    }
}
