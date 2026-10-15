package org.enyo.lumen.client.dev;

import java.util.ArrayList;
import org.enyo.lumen.client.LumenClient;

/** Render-thread measurements enabled only by the container regression run. */
public final class ContainerFrameTimings {
    public static final boolean ACTIVE = Boolean.getBoolean("lumen.containerSmokeTest");
    private static String phase;
    private static long start, gui, previous;
    private static final ArrayList<double[]> samples = new ArrayList<>();
    public static void begin() { if(ACTIVE){start=System.nanoTime();gui=start;} }
    public static void gui() { if(ACTIVE)gui=System.nanoTime(); }
    public static void end() {
        if(!ACTIVE||phase==null)return;
        long now=System.nanoTime();
        if(previous!=0)samples.add(new double[]{(start-previous)/1e6,(gui-start)/1e6,(now-gui)/1e6});
        previous=start;
    }
    public static void reset(String name){phase=name;previous=0;samples.clear();}
    public static void report(){
        if(samples.size()<10)throw new AssertionError("Not enough rendered container frames");
        double frame=0,world=0,ui=0;for(var sample:samples){frame+=sample[0];world+=sample[1];ui+=sample[2];}
        var sorted=samples.stream().mapToDouble(s->s[0]).sorted().toArray();
        LumenClient.LOGGER.info("CONTAINER_TIMING {}: {} frames, interval {} ms, world CPU {} ms, GUI CPU {} ms, p95 interval {} ms",phase,samples.size(),frame/samples.size(),world/samples.size(),ui/samples.size(),sorted[(int)(sorted.length*.95)]);
        phase=null;
    }
}
