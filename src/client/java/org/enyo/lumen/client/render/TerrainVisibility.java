package org.enyo.lumen.client.render;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Exact-view cache: movement never relies on delayed occlusion results. Render thread only. */
public final class TerrainVisibility {
    private final Matrix4f matrix=new Matrix4f();
    private Object world;
    private double x,y,z;
    private long revision;
    private int width,height;
    private long epoch=1;
    private int stableFrames;
    public long update(Object world,Matrix4fc matrix,double x,double y,double z,long revision,int width,int height) {
        if(this.world!=world||!this.matrix.equals(matrix)||this.x!=x||this.y!=y||this.z!=z||this.revision!=revision||this.width!=width||this.height!=height){
            this.world=world;this.matrix.set(matrix);this.x=x;this.y=y;this.z=z;
            this.revision=revision;this.width=width;this.height=height;invalidate();
        } else if(stableFrames<3)stableFrames++;
        return epoch;
    }
    public void invalidate(){epoch++;stableFrames=0;}
    public void clear(){world=null;invalidate();}
    public long epoch(){return epoch;}
    public boolean stable(){return stableFrames>=3;}
    public static boolean hidden(long resultEpoch,long currentEpoch,boolean zeroSamples){return resultEpoch==currentEpoch&&zeroSamples;}
    /** Clipped near-plane boxes can report zero samples despite containing visible terrain. */
    public static boolean beyondNearPlane(Matrix4fc m,float x,float y,float z,float sx,float sy,float sz) {
        for(int corner=0;corner<8;corner++){
            float px=x+((corner&1)==0?0:sx),py=y+((corner&2)==0?0:sy),pz=z+((corner&4)==0?0:sz);
            float w=m.m03()*px+m.m13()*py+m.m23()*pz+m.m33();
            float depth=m.m02()*px+m.m12()*py+m.m22()*pz+m.m32();
            if(!Float.isFinite(w)||!Float.isFinite(depth)||w<=0||depth>=w)return false;
        }
        return true;
    }
}
