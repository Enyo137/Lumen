package org.enyo.lumen.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.function.IntUnaryOperator;

/** Linear data filtering and Iris-compatible LabPBR categorical channel reduction. */
public final class PbrMipmaps {
    private PbrMipmaps() { }
    public static int blend(int a,int b,int c,int d,boolean labSpecular) {
        int result=0;
        for(int shift=0;shift<32;shift+=8){
            int x=(a>>>shift)&255,y=(b>>>shift)&255,z=(c>>>shift)&255,w=(d>>>shift)&255;
            IntUnaryOperator category=shift==8?v->v<230?0:v-229:shift==0?v->v<65?0:1:v->v<255?0:1;
            int value=labSpecular&&shift!=16?discrete(x,y,z,w,category):(x+y+z+w)/4;
            result|=value<<shift;
        }return result;
    }
    public static int discrete(int a,int b,int c,int d,IntUnaryOperator category) {
        int x=category.applyAsInt(a),y=category.applyAsInt(b),z=category.applyAsInt(c),w=category.applyAsInt(d);
        int selected=x==y||x==z?x:z==w?z:x==w?x:y==z||y==w?y:x;
        int sum=0,count=0;if(x==selected){sum+=a;count++;}if(y==selected){sum+=b;count++;}if(z==selected){sum+=c;count++;}if(w==selected){sum+=d;count++;}
        return sum/count;
    }
    public static NativeImage downsample(NativeImage source,boolean labSpecular) {
        int width=Math.max(1,source.getWidth()/2),height=Math.max(1,source.getHeight()/2);var image=new NativeImage(width,height,false);
        downsample(source,image,labSpecular);return image;
    }
    static void downsample(NativeImage source,NativeImage image,boolean labSpecular) {
        int width=image.getWidth(),height=image.getHeight();
        for(int y=0;y<height;y++)for(int x=0;x<width;x++){
            int x0=Math.min(source.getWidth()-1,x*2),x1=Math.min(source.getWidth()-1,x*2+1),y0=Math.min(source.getHeight()-1,y*2),y1=Math.min(source.getHeight()-1,y*2+1);
            image.setPixel(x,y,blend(source.getPixel(x0,y0),source.getPixel(x1,y0),source.getPixel(x0,y1),source.getPixel(x1,y1),labSpecular));
        }
    }
}
