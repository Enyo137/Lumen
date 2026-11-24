package org.enyo.lumen.client.dev;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.buffers.GpuBuffer;
import java.util.concurrent.CompletableFuture;

/** Development-only readback at world-pass completion, before hand depth is cleared. */
public final class TerrainDepthParity {
    private static CompletableFuture<float[]> pending;
    public static CompletableFuture<float[]> capture(){
        if(pending!=null)throw new IllegalStateException("A terrain capture is already pending");
        return pending=new CompletableFuture<>();
    }
    public static void frame(RenderTarget target){
        if(pending==null)return;
        var future=pending;pending=null;int pixels=target.width*target.height;
        var buffer=RenderSystem.getDevice().createBuffer(()->"Terrain depth parity",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,(long)pixels*4);
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(target.getDepthTexture(),buffer,0,()->{
            try(var mapped=buffer.map(true,false)){
                float[] depth=new float[pixels];mapped.data().order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer().get(depth);future.complete(depth);
            }catch(Throwable failure){future.completeExceptionally(failure);}finally{buffer.close();}
        },0);
    }
    public static void compare(float[] original,float[] optimized){
        if(original.length!=optimized.length)throw new AssertionError("Terrain comparison resized");
        int mismatches=0;float maximum=0;
        boolean hasGeometry=false;
        for(int i=0;i<original.length;i++){
            hasGeometry |= original[i] > 0;
            float difference=Math.abs(original[i]-optimized[i]);
            if(!Float.isFinite(difference)||difference>1e-6f){mismatches++;maximum=Math.max(maximum,difference);}
        }
        if(!hasGeometry)throw new AssertionError("The terrain baseline only contains cleared depth");
        if(mismatches>0)throw new AssertionError("Terrain depth differs at "+mismatches+" pixels, max="+maximum);
    }
    private TerrainDepthParity(){}
}
