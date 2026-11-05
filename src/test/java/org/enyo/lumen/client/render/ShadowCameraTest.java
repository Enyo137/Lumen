package org.enyo.lumen.client.render;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.joml.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ShadowCameraTest {
    @Test void disabledPackCullingRetainsArbitraryOffscreenBoundsAndResets(){
        var camera=new ShadowCamera();var context=frame(0);camera.update(context,spec);camera.legacy(context,spec);
        camera.cullingDirective("false");assertTrue(camera.intersects(100000,100000,100000,context));
        camera.update(context,spec);camera.legacy(context,spec);camera.cullingDirective("distance");
        assertFalse(camera.intersects(100000,100000,100000,context));
    }
    private final NativeShaderPack.Shadow spec = new NativeShaderPack.Shadow(1024,64,0.001f,1.5f,2);
    private FrameContext frame(double x) {
        var f = FrameContext.empty();
        return new FrameContext(f.projection(),f.view(),new Vector3d(x,64,0),"minecraft:overworld",this,0,0,0,0,0,0,0,0,0,f.fogColor(),f.fogDistances(),128,0,f.jitter());
    }
    @Test void depthRunsFromLightToGroundWithNoVerticalSingularity() {
        var camera = new ShadowCamera(); camera.update(frame(0),spec);
        var ground=camera.matrix.transformPosition(new Vector3f());
        var roof=camera.matrix.transformPosition(new Vector3f(0,5,0));
        assertTrue(camera.valid); assertTrue(roof.z<ground.z);
        assertTrue(ground.z>0 && ground.z<1);
        assertTrue(camera.intersects(0,64,-16,frame(0)));
        assertFalse(camera.intersects(2000,64,0,frame(0)));
    }
    @Test void absoluteLightGridStaysStableWithinOneTexel() {
        var a=new ShadowCamera(); var b=new ShadowCamera();
        a.update(frame(0),spec); b.update(frame(0.01),spec);
        var p=a.matrix.transformPosition(new Vector3f(3,0,4));
        var q=b.matrix.transformPosition(new Vector3f(2.99f,0,4));
        assertEquals(p.x,q.x,1e-6); assertEquals(p.y,q.y,1e-6);
    }
    @Test void originalShadowDepthUsesIrisSignedNearPlaneAndRoofOccludesGround(){
        var camera=new ShadowCamera();camera.update(frame(0),spec);camera.legacy(frame(0),spec);
        var ground=camera.matrix.transformPosition(new Vector3f());
        var roof=camera.matrix.transformPosition(new Vector3f(0,5,0));
        assertEquals(160f/416f,ground.z,1e-6);
        assertEquals(5f/416f,ground.z-roof.z,1e-6);
        // Solas applies its OpenGL shadow depth compression before mapping to [0,1].
        assertTrue(roof.z*.2f+.4f<ground.z*.2f+.4f);
        assertEquals(0,ground.x,1e-6);assertEquals(0,ground.y,1e-6);
    }
    @Test void regionBroadPhaseNeverDropsAnIntersectingSection(){
        for(boolean legacy:new boolean[]{false,true})for(double position:new double[]{-513.25,0,512.5}){
            var context=frame(position);var camera=new ShadowCamera();camera.update(context,spec);
            if(legacy)camera.legacy(context,spec);
            int rejected=0;
            for(int x=-1024;x<=1024;x+=128)for(int y=-64;y<=192;y+=64)for(int z=-512;z<=512;z+=128){
                boolean parent=camera.intersects(x,y,z,x+128,y+64,z+128,context);
                if(!parent)rejected++;
                for(int dx=0;dx<128;dx+=16)for(int dy=0;dy<64;dy+=16)for(int dz=0;dz<128;dz+=16){
                    boolean child=camera.intersects(x+dx,y+dy,z+dz,context);
                    assertTrue(parent||!child,"Broad phase must contain every accepted section");
                    assertEquals(child,camera.intersects(new net.minecraft.world.phys.AABB(x+dx,y+dy,z+dz,x+dx+16,y+dy+16,z+dz+16),context));
                }
            }
            assertTrue(rejected>0,"Distant resident regions must be skipped");
        }
    }
}
