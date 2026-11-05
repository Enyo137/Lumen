package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.List;
import java.util.Optional;
import org.enyo.lumen.client.LumenClient;

/** GPU comparison of optimized and area reductions against an independent CPU area reference. */
public final class MipmapSmokeTest {
    private static final int[][] SIZES={{8,8},{10,6},{9,7},{10,7},{1,8},{8,1},{2,2},{1920,1080}};
    private MipmapSmokeTest() {}
    public static void run(Runnable next){run(0,next);}
    private static void run(int test,Runnable next){
        if(test==SIZES.length){LumenClient.LOGGER.info("LUMEN_MIPMAP: PASS (even, odd, mixed, singleton axes and 1080p HDR reductions)");next.run();return;}
        int width=SIZES[test][0],height=SIZES[test][1],outWidth=Math.max(1,width/2),outHeight=Math.max(1,height/2);
        var device=RenderSystem.getDevice();
        int usage=GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_SRC;
        var source=device.createTexture("Mipmap reference source",usage,GpuFormat.RGBA32_FLOAT,width,height,1,1);
        var dest=device.createTexture("Mipmap reference destination",usage,GpuFormat.RGBA32_FLOAT,outWidth,outHeight,1,1);
        var sourceView=device.createTextureView(source);var destView=device.createTextureView(dest);
        var fill=new ShaderProgram("mip-test/fill-"+test,ShaderProgram.FULLSCREEN_VERTEX,"""
            #version 450
            layout(location=0) out vec4 color;
            void main(){ivec2 p=ivec2(gl_FragCoord.xy);color=vec4(float((p.x*13+p.y*7)%31)*0.25,float((p.x+p.y)%2)*32.0,-2.0,1.0);}
            """,List.of(),List.of(GpuFormat.RGBA32_FLOAT),false);
        var reduce=new ShaderProgram("mip-test/reduce-"+test,ShaderProgram.FULLSCREEN_VERTEX,
            VulkanPackRenderer.evenMipSize(width,height)?ShaderProgram.EVEN_MIP_FRAGMENT:ShaderProgram.MIP_FRAGMENT,
            List.of("Source"),List.of(GpuFormat.RGBA32_FLOAT),false);
        fill.compile();reduce.compile();var encoder=device.createCommandEncoder();
        try(var pass=encoder.createRenderPass(()->"Mipmap reference pattern",sourceView,Optional.empty())){
            pass.setPipeline(NativePipelines.resolve(fill.pipeline));pass.draw(3,1,0,0);
        }
        try(var pass=encoder.createRenderPass(()->"Mipmap reduction",destView,Optional.empty())){
            pass.setPipeline(NativePipelines.resolve(reduce.pipeline));
            pass.setUniform("Source",sourceView,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));pass.draw(3,1,0,0);
        }
        // An isolated paired GPU measurement avoids attributing whole-game variance to this kernel.
        var reference=width==1920?new ShaderProgram("mip-test/area-reference",ShaderProgram.FULLSCREEN_VERTEX,
            ShaderProgram.MIP_FRAGMENT,List.of("Source"),List.of(GpuFormat.RGBA32_FLOAT),false):null;
        var queries=reference==null?null:device.createTimestampQueryPool(20);
        if(reference!=null){
            reference.compile();
            for(int group=0;group<10;group++){
                var pipeline=NativePipelines.resolve((group%2==0?reference:reduce).pipeline);
                encoder.writeTimestamp(queries,group*2);
                for(int repeat=0;repeat<32;repeat++)try(var pass=encoder.createRenderPass(()->"Mipmap paired GPU measurement",destView,Optional.empty())){
                    pass.setPipeline(pipeline);pass.setUniform("Source",sourceView,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));pass.draw(3,1,0,0);
                }
                encoder.writeTimestamp(queries,group*2+1);
            }
        }
        var readback=device.createBuffer(()->"Mipmap reference readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,(long)outWidth*outHeight*16);
        encoder.copyTextureToBuffer(dest,readback,0,()->{
            try(var mapped=readback.map(true,false)){
                var data=mapped.data().order(java.nio.ByteOrder.nativeOrder());
                for(int y=0;y<outHeight;y++)for(int x=0;x<outWidth;x++){
                    double left=(double)x*width/outWidth,right=(double)(x+1)*width/outWidth;
                    double top=(double)y*height/outHeight,bottom=(double)(y+1)*height/outHeight;
                    double red=0,green=0;
                    for(int sy=(int)top;sy<Math.ceil(bottom);sy++)for(int sx=(int)left;sx<Math.ceil(right);sx++){
                        double weight=(Math.min(right,sx+1)-Math.max(left,sx))*(Math.min(bottom,sy+1)-Math.max(top,sy));
                        red+=((sx*13+sy*7)%31)*.25*weight;green+=((sx+sy)%2)*32*weight;
                    }
                    double area=(right-left)*(bottom-top);int offset=(y*outWidth+x)*16;
                    check(data.getFloat(offset),red/area,width,height,x,y);
                    check(data.getFloat(offset+4),green/area,width,height,x,y);
                    check(data.getFloat(offset+8),-2,width,height,x,y);check(data.getFloat(offset+12),1,width,height,x,y);
                }
                if(queries!=null){
                    var values=queries.getValues(0,20);double areaNs=0,evenNs=0;
                    // First pair warms each kernel; subsequent four pairs use identical data and barriers.
                    for(int group=2;group<10;group++){
                        double nanos=(values[group*2+1].orElseThrow()-values[group*2].orElseThrow())*(double)device.getDeviceInfo().timestampPeriod();
                        if(group%2==0)areaNs+=nanos;else evenNs+=nanos;
                    }
                    LumenClient.LOGGER.info("LUMEN_MIPMAP_GPU: 1920x1080 RGBA32_FLOAT to 960x540, areaMicroseconds={}, evenMicroseconds={}, reductionsPerVariant=128",areaNs/128/1000,evenNs/128/1000);
                }
            }catch(Exception failure){
                LumenClient.LOGGER.error("LUMEN_MIPMAP: FAIL",failure);net.minecraft.client.Minecraft.getInstance().stop();return;
            }finally{
                readback.close();sourceView.close();destView.close();source.close();dest.close();fill.retire();reduce.retire();
                if(queries!=null)queries.close();if(reference!=null)reference.retire();
            }
            run(test+1,next);
        },0);
    }
    private static void check(float actual,double expected,int width,int height,int x,int y){
        if(!Float.isFinite(actual)||Math.abs(actual-expected)>.002)throw new IllegalStateException("Mip "+width+"x"+height+" at "+x+","+y+": expected "+expected+", got "+actual);
    }
}
