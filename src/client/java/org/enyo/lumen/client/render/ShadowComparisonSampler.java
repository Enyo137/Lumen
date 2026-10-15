package org.enyo.lumen.client.render;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.*;
import java.util.OptionalDouble;
/** Scope comparison creation; ordinary Minecraft samplers keep their original state. */
public final class ShadowComparisonSampler {
    private static final ThreadLocal<Boolean> creating=ThreadLocal.withInitial(()->false);
    private ShadowComparisonSampler(){}
    public static boolean creating(){return creating.get();}
    static GpuSampler create(boolean linear){
        creating.set(true);try {var filter=linear?FilterMode.LINEAR:FilterMode.NEAREST;
            return RenderSystem.getDevice().createSampler(AddressMode.CLAMP_TO_EDGE,AddressMode.CLAMP_TO_EDGE,filter,filter,1,OptionalDouble.empty());
        }finally{creating.remove();}
    }
}