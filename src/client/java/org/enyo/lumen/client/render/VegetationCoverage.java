package org.enyo.lumen.client.render;

/** Load-time alpha distribution fitting. No atlas reads, RGB changes or base-level edits. */
public final class VegetationCoverage {
    private VegetationCoverage() {}
    // Bilinear, clamp-to-frame integration; includes the transparent border, unlike an (n-1)^2 interior.
    public static double coverage(float[] alpha,int width,int height,double cutoff) {
        int covered=0;
        for(int y=0;y<height;y++)for(int x=0;x<width;x++)for(int sy=0;sy<4;sy++)for(int sx=0;sx<4;sx++) {
            double px=x+(sx+.5)/4-.5,py=y+(sy+.5)/4-.5;
            int ix=(int)Math.floor(px),iy=(int)Math.floor(py);double fx=px-ix,fy=py-iy;
            double a=at(alpha,width,height,ix,iy)*(1-fx)+at(alpha,width,height,ix+1,iy)*fx;
            double b=at(alpha,width,height,ix,iy+1)*(1-fx)+at(alpha,width,height,ix+1,iy+1)*fx;
            if(a*(1-fy)+b*fy>cutoff)covered++;
        }
        return covered/(double)(width*height*16);
    }
    private static float at(float[] a,int w,int h,int x,int y){return a[Math.clamp(y,0,h-1)*w+Math.clamp(x,0,w-1)];}
    public static float[] downsample(float[] source,int width,int height) {
        int w=Math.max(1,width/2),h=Math.max(1,height/2);float[] result=new float[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)result[y*w+x]=(at(source,width,height,x*2,y*2)+at(source,width,height,x*2+1,y*2)+at(source,width,height,x*2,y*2+1)+at(source,width,height,x*2+1,y*2+1))*.25f;
        return result;
    }
    private static double threshold(float[] a,int w,int h,double target){
        double lo=0,hi=1;
        for(int i=0;i<12;i++){double mid=(lo+hi)*.5;if(coverage(a,w,h,mid)>target)lo=mid;else hi=mid;}
        return (lo+hi)*.5;
    }
    /** Fits native .5 and legacy .1 tests; degenerate tiny mips use a conservative cap or mean alpha. */
    public static float[] fit(float[] mean,int w,int h,double lowCoverage,double highCoverage) {
        mean=mean.clone();for(int i=0;i<mean.length;i++)mean[i]=Math.round(mean[i]*255)/255f;
        double low=threshold(mean,w,h,lowCoverage),high=threshold(mean,w,h,highCoverage);
        float[] result=mean.clone();
        if(high-low<1.0/255 || low<1.0/255 || high>254.0/255){
            // Subtexel silhouettes cannot represent fractional coverage at two thresholds.
            // Prefer disappearance to a full opaque sprite when less than half was covered.
            float cap=lowCoverage<.5?25/255f:highCoverage<.5?127/255f:1;
            for(int i=0;i<result.length;i++)result[i]=Math.min(result[i],cap);
            return better(result,mean,w,h,lowCoverage,highCoverage)?result:mean.clone();
        }
        for(int i=0;i<result.length;i++) {
            double a=mean[i];double mapped=a<low?a*.1/low:a<high?.1+(a-low)*.4/(high-low):.5+(a-high)*.5/(1-high);
            result[i]=(float)(Math.round(Math.clamp(mapped,0,1)*255)/255.0);
        }

        return better(result,mean,w,h,lowCoverage,highCoverage)?result:mean.clone();
    }
    private static boolean better(float[] candidate,float[] mean,int w,int h,double low,double high){
        return Math.abs(coverage(candidate,w,h,.1)-low)<=Math.abs(coverage(mean,w,h,.1)-low)
            && Math.abs(coverage(candidate,w,h,.5)-high)<=Math.abs(coverage(mean,w,h,.5)-high);
    }
}
