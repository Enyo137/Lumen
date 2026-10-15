package org.enyo.lumen.client.render;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Source state survives mesh sorting and pack changes; zero denotes an unstamped quad. */
public final class LegacyTerrainStamp {
    private LegacyTerrainStamp(){}
    public static final class Scope {
        final int state;
        Scope(int state){this.state=state;}
    }
    private static final ThreadLocal<Scope> CURRENT=new ThreadLocal<>();
    public static Scope enter(BlockState state){
        Scope previous=CURRENT.get();
        int id=Block.getId(state);
        CURRENT.set(new Scope(VulkanPackRenderer.isVulkan()&&id>=0&&id<65535?id+1:0));
        return previous;
    }
    public static void restore(Scope previous){if(previous==null)CURRENT.remove();else CURRENT.set(previous);}
    public static int state(){var scope=CURRENT.get();return scope==null?0:scope.state;}
    public static int stampLight(int light){
        var scope=CURRENT.get();if(scope==null||scope.state==0)return light;
        return lightWord(light,scope.state);
    }
    public static int lightWord(int light,int stamp){return (light&0x00ff00ff)|((stamp&255)<<8)|((stamp&65280)<<16);}
    public static int positionHi(int original,int stamp,int vertex){return (original&0x3fffffff)|((stamp>>>(vertex*4)&3)<<30);}
    public static int positionLo(int original,int stamp,int vertex){return (original&0x3fffffff)|((stamp>>>(vertex*4+2)&3)<<30);}
}
