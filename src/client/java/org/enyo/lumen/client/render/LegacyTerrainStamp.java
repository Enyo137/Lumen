package org.enyo.lumen.client.render;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Source state survives mesh sorting and pack changes; zero denotes an unstamped quad. */
public final class LegacyTerrainStamp {
    private LegacyTerrainStamp(){}
    private static final class State {
        int stamp;
        BlockState source;
        int sourceStamp;
    }
    private static final ThreadLocal<State> CURRENT=ThreadLocal.withInitial(State::new);
    public static int enter(BlockState state){
        var local=CURRENT.get();
        if(local.source!=state){
            int id=Block.getId(state);
            local.source=state;
            local.sourceStamp=id>=0&&id<65535?id+1:0;
        }
        int previous=local.stamp;
        local.stamp=VulkanPackRenderer.isVulkan()?local.sourceStamp:0;
        return previous;
    }
    public static void restore(int previous){CURRENT.get().stamp=previous;}
    public static int state(){return CURRENT.get().stamp;}
    public static int stampLight(int light){
        int stamp=state();if(stamp==0)return light;
        return lightWord(light,stamp);
    }
    public static int lightWord(int light,int stamp){return (light&0x00ff00ff)|((stamp&255)<<8)|((stamp&65280)<<16);}
    public static int positionHi(int original,int stamp,int vertex){return (original&0x3fffffff)|((stamp>>>(vertex*4)&3)<<30);}
    public static int positionLo(int original,int stamp,int vertex){return (original&0x3fffffff)|((stamp>>>(vertex*4+2)&3)<<30);}
}
