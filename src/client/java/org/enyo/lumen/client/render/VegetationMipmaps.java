package org.enyo.lumen.client.render;

import com.mojang.blaze3d.platform.NativeImage;

/** Frame-local processing shared by sprite loading and regression tests. */
public final class VegetationMipmaps {
    private VegetationMipmaps() {}
    public static int correct(NativeImage[] images,int width,int height) {
        NativeImage base=images[0];int correctedLevels=0;
        for(int oy=0;oy<base.getHeight();oy+=height)for(int ox=0;ox<base.getWidth();ox+=width) {
            float[] alpha=new float[width*height];
            for(int y=0;y<height;y++)for(int x=0;x<width;x++)alpha[y*width+x]=(base.getPixel(ox+x,oy+y)>>>24)/255f;
            boolean partial=false;for(float a:alpha)if(a>0 && a<1){partial=true;break;}if(partial)continue;
            double low=VegetationCoverage.coverage(alpha,width,height,.1),high=VegetationCoverage.coverage(alpha,width,height,.5);
            int w=width,h=height;
            for(int level=1;level<images.length && w>=2 && h>=2;level++) {
                alpha=VegetationCoverage.downsample(alpha,w,h);w/=2;h/=2;
                float[] corrected=VegetationCoverage.fit(alpha,w,h,low,high);NativeImage image=images[level];correctedLevels++;
                for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
                    int px=(ox>>level)+x,py=(oy>>level)+y;
                    int original=image.getPixel(px,py);
                    // Positive-weight atlas filtering cannot gain coverage when every alpha is bounded.
                    int alphaByte=Math.min(original>>>24,Math.round(corrected[y*w+x]*255));
                    image.setPixel(px,py,(original&0xffffff)|(alphaByte<<24));
                }
            }
        }
        return correctedLevels;
    }
}
