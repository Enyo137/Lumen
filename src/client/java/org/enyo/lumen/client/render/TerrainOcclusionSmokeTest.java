package org.enyo.lumen.client.render;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import java.util.Optional;
import java.util.OptionalDouble;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Known-depth boxes prove hidden/visible query polarity without depending on world terrain. */
public final class TerrainOcclusionSmokeTest {
    public static final class Result implements TerrainOcclusionRegion {
        long epoch;boolean hidden;int updates;
        public long lumen$testedEpoch(){return epoch;}
        public boolean lumen$hidden(){return hidden;}
        public void lumen$visibility(long epoch,boolean hidden){this.epoch=epoch;this.hidden=hidden;updates++;}
    }
    private static TextureTarget target;
    private static Result hidden,visible,fullRegion;
    private static int verified;
    public static void start() {
        target=new TextureTarget("Lumen terrain query proof",64,64,GpuFormat.RGBA8_UNORM,GpuFormat.D32_FLOAT);
        TerrainOcclusion.proofBegin(target,new Matrix4f().scaling(1f/256f).m32(0.1f),64,64);
        hidden=new Result();visible=new Result();fullRegion=new Result();verified=0;
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Terrain query proof",
                target.getColorTextureView(),Optional.of(new Vector4f(0.25f,0.5f,0.75f,1)),target.getDepthTextureView(),OptionalDouble.of(0.5))){
            // A region's origin can be occluded while geometry elsewhere in it is visible.
            // The old mask-sized box stays behind .5; the actual region crosses in front.
            TerrainOcclusion.query(pass,hidden,0,0,0,7,3,7);
            TerrainOcclusion.query(pass,visible,0,0,128,8,4,8);
            TerrainOcclusion.query(pass,fullRegion,0,0,0,SodiumTerrainBounds.WIDTH_BLOCKS,
                    SodiumTerrainBounds.HEIGHT_BLOCKS,SodiumTerrainBounds.LENGTH_BLOCKS);
        }
        TerrainOcclusion.endFrame();
        for(boolean depth:new boolean[]{false,true}){
            var buffer=RenderSystem.getDevice().createBuffer(()->"Terrain query preservation proof",
                com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ,64*64*4);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(depth?target.getDepthTexture():target.getColorTexture(),buffer,0,()->{
                try(var mapped=buffer.map(true,false)){
                    var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());
                    for(int i=0;i<64*64;i++){
                        if(depth){if(data.getFloat(i*4)!=0.5f)throw new AssertionError("Terrain query modified depth");}
                        else if(Math.abs((data.get(i*4)&255)-64)>1||Math.abs((data.get(i*4+1)&255)-128)>1||Math.abs((data.get(i*4+2)&255)-191)>1||(data.get(i*4+3)&255)!=255)
                            throw new AssertionError("Terrain query modified color");
                    }
                    verified++;
                } finally {buffer.close();}
            },0);
        }
    }
    public static boolean complete() {
        TerrainOcclusion.beginFrame();TerrainOcclusion.endFrame();
        if(hidden.updates<2||visible.updates<2||fullRegion.updates<2||verified<2)return false;
        if(!hidden.hidden||visible.hidden||fullRegion.hidden)throw new AssertionError("Terrain GPU query bounds/polarity failed: hidden="+hidden.hidden+", visible="+visible.hidden+", fullRegion="+fullRegion.hidden);
        target.destroyBuffers();target=null;return true;
    }
    private TerrainOcclusionSmokeTest() {}
}
