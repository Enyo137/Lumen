package org.enyo.lumen.client.render;

import org.enyo.lumen.client.pack.NativeShaderPack;
import org.joml.Matrix4f;
import org.joml.Matrix3d;
import org.joml.Matrix3f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.FrustumIntersection;

/** Conventional zero-to-one depth, camera-relative light space, snapped in absolute light XY. */
public final class ShadowCamera {
    public final Matrix4f matrix = new Matrix4f();
    public final Matrix4f view = new Matrix4f(),projection=new Matrix4f();
    public final Vector3f direction = new Vector3f();
    public boolean moon;
    public boolean valid;
    private final FrustumIntersection frustum = new FrustumIntersection();
    private float legacyRange;
    private float sunPathRotation;
    private boolean cullingDisabled;
    void cullingDirective(String value){cullingDisabled="false".equals(value);}
    float sunPathRotation(){return sunPathRotation;}
    void legacy(FrameContext context,NativeShaderPack.Shadow spec){
        valid=context.worldIdentity()!=null;legacyRange=spec.distance();
        float angle=moon?context.moonAngle():context.sunAngle();
        view.identity().rotateX((float)(Math.PI/2)).rotateZ(-angle).rotateX((float)Math.toRadians(spec.sunPathRotation()));
        direction.set(0,0,1);new Matrix3f(view).transpose().transform(direction).normalize();
        if(spec.interval()>0){
            double size=spec.interval(),half=size/2;var position=context.camera();
            view.translate((float)(position.x%size-half),(float)(position.y%size-half),(float)(position.z%size-half));
        }
        if(spec.fov()>0)projection.setPerspective((float)Math.toRadians(spec.fov()),1,spec.nearPlane(),spec.farPlane(),true);
        else projection.setOrtho(-spec.distance(),spec.distance(),-spec.distance(),spec.distance(),-160,256,true);
        matrix.set(projection).mul(view);frustum.set(matrix,true);
    }
    public void update(FrameContext context, NativeShaderPack.Shadow spec) {
        cullingDisabled=false;
        legacyRange=0;
        sunPathRotation=spec.sunPathRotation();
        direction.set(-(float)Math.sin(context.sunAngle()), (float)Math.cos(context.sunAngle()), 0).normalize();
        moon=spec.moon()&&direction.y<=0.02f;
        if(moon)direction.set(-(float)Math.sin(context.moonAngle()),(float)Math.cos(context.moonAngle()),0).normalize();
        direction.rotateX((float)Math.toRadians(spec.sunPathRotation()));
        valid = context.worldIdentity() != null && context.dimension().equals("minecraft:overworld") && direction.y > 0.02f;
        float d = spec.distance();
        var up = Math.abs(direction.y) > 0.99f ? new Vector3f(0, 0, 1) : new Vector3f(0, 1, 0);
        view.setLookAt(new Vector3f(direction).mul(2 * d), new Vector3f(), up);
        var absolute = new Matrix3d(view).transform(new Vector3d(context.camera()));
        double texel = spec.interval()>0?spec.interval():2.0 * d / spec.resolution();
        view.m30(view.m30() + (float)(absolute.x - Math.rint(absolute.x / texel) * texel));
        view.m31(view.m31() + (float)(absolute.y - Math.rint(absolute.y / texel) * texel));
        if(spec.fov()>0)projection.setPerspective((float)Math.toRadians(spec.fov()),1,spec.nearPlane(),spec.farPlane(),true);
        else projection.setOrtho(-d,d,-d,d,spec.nearPlane(),spec.farPlane(),true);
        matrix.set(projection).mul(view);
        frustum.set(matrix, true);
    }
    public boolean intersects(double x, double y, double z, FrameContext context) {
        return intersects(x,y,z,x+16,y+16,z+16,context);
    }
    /** Allocation-free broad phase. Legacy packs retain their conservative horizontal bounds. */
    public boolean intersects(double x,double y,double z,double maxX,double maxY,double maxZ,FrameContext context) {
        if(cullingDisabled)return true;
        var p=context.camera();
        if(legacyRange>0)return maxX>=p.x-legacyRange&&x<=p.x+legacyRange&&maxZ>=p.z-legacyRange&&z<=p.z+legacyRange;
        return frustum.testAab((float)(x-p.x),(float)(y-p.y),(float)(z-p.z),
                (float)(maxX-p.x),(float)(maxY-p.y),(float)(maxZ-p.z));
    }
    public boolean intersects(net.minecraft.world.phys.AABB box,FrameContext context) {
        return intersects(box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ,context);
    }
}
