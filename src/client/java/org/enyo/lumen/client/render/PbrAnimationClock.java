package org.enyo.lumen.client.render;
import java.util.*;
import net.minecraft.client.renderer.texture.SpriteContents;
public final class PbrAnimationClock {
    public record Frame(int current,int next,float fraction) { }
    private static final Map<SpriteContents,Frame> FRAMES=new WeakHashMap<>();
    private static final Map<SpriteContents.AnimationState,SpriteContents> SPRITES=new WeakHashMap<>();
    private PbrAnimationClock() { }
    public static void set(SpriteContents sprite,int current,int next,float fraction){FRAMES.put(sprite,new Frame(current,next,fraction));}
    public static void register(SpriteContents.AnimationState state,SpriteContents sprite){if(state!=null)SPRITES.put(state,sprite);}
    public static void set(SpriteContents.AnimationState state,int current,int next,float fraction){var sprite=SPRITES.get(state);if(sprite!=null)set(sprite,current,next,fraction);}
    static Frame frame(SpriteContents sprite){return FRAMES.getOrDefault(sprite,new Frame(0,0,0));}
}
