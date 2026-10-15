package org.enyo.lumen.client.render;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Map;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Water exclusion follows the submitted boat pose, including interpolation and rocking. */
public final class BoatWaterMask {
    public static final String IMAGE="lumen_boat_masks";
    private static final ArrayList<Matrix4f> poses=new ArrayList<>();
    private static final Matrix4f projection=new Matrix4f();
    private static int count;
    /** Used only by the development regression to simulate a missing native patch. */
    public static boolean debugSkipNative,debugDisableCutout;
    private BoatWaterMask(){}
    public static void resources(Map<String,NativeShaderPack.StorageImage> images){
        images.put(IMAGE,new NativeShaderPack.StorageImage("RGBA32_FLOAT",4,16,1,true,false,false,false));
    }
    public static void beginFrame(Matrix4fc nativeProjection,Matrix4fc view){projection.set(nativeProjection).mul(view);count=0;}
    public static void capture(Matrix4fc pose){
        if(ShadowRenderer.drawing!=null)return;
        var manager=org.enyo.lumen.client.LumenShaderManager.INSTANCE;
        var renderer=manager==null?null:manager.activeRenderer();
        if(renderer==null||!renderer.boatMasksEnabled())return;
        if(count==poses.size())poses.add(new Matrix4f());
        poses.get(count++).set(projection).mul(pose).invert();
    }
    static void upload(ComputeGraph graph){
        if(!graph.hasImage(IMAGE))return;
        int height=graph.imageHeight(IMAGE);
        if(count+1>height){height=Math.max(height,Integer.highestOneBit(count)<<1);graph.growImage(IMAGE,4,height);}
        // One small upload per frame; unused rows are inaccessible via the count.
        // Boat counts can exceed the thread's native stack capacity.
        ByteBuffer data=org.lwjgl.system.MemoryUtil.memAlloc((count+1)*64).order(ByteOrder.nativeOrder());
        try{
            org.lwjgl.system.MemoryUtil.memSet(data,0);data.putFloat(0,count);
            for(int i=0;i<count;i++)poses.get(i).get((i+1)*64,data);
            graph.uploadRegion(IMAGE,0,0,0,4,count+1,1,data);
        }finally{org.lwjgl.system.MemoryUtil.memFree(data);}
    }
    public static final String GLSL="""
        bool lumen_waterInsideBoat(vec4 clip){
            int count=int(texelFetch(LumenVolume_lumen_boat_masks,ivec2(0,0),0).x);
            for(int i=1;i<=count;i++){
                mat4 inversePose=mat4(texelFetch(LumenVolume_lumen_boat_masks,ivec2(0,i),0),
                    texelFetch(LumenVolume_lumen_boat_masks,ivec2(1,i),0),
                    texelFetch(LumenVolume_lumen_boat_masks,ivec2(2,i),0),
                    texelFetch(LumenVolume_lumen_boat_masks,ivec2(3,i),0));
                vec4 local=inversePose*clip;
                if(abs(local.w)<1e-8)continue;
                vec3 p=local.xyz/local.w;
                // Native water-patch footprint: 28 by 16 model pixels. Extend
                // vertically through the hull, never to adjacent water surfaces.
                if(abs(p.x)<0.875&&abs(p.z)<0.5&&p.y> -0.22&&p.y<0.6)return true;
            }
            return false;
        }
        """;
}
