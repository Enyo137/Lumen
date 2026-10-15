package org.enyo.lumen.client.render;

import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;

/** Tangents computed from model positions/UVs before rasterization, including mirrored UVs. */
public final class BakedTangents {
    private BakedTangents() { }
    public static Vector4f bake(Vector3fc a,Vector3fc b,Vector3fc c,Vector2fc u,Vector2fc v,Vector2fc w) {
        var e1=new Vector3f(b).sub(a);var e2=new Vector3f(c).sub(a);var n=new Vector3f(e1).cross(e2);
        if(n.lengthSquared()<1e-15f)return new Vector4f(1,0,0,1);n.normalize();
        var d1=new Vector2f(v).sub(u);var d2=new Vector2f(w).sub(u);float det=d1.x*d2.y-d1.y*d2.x;
        if(Math.abs(det)<1e-12f) {
            var axis=Math.abs(n.z)<0.99f?new Vector3f(0,0,1):new Vector3f(0,1,0);
            return new Vector4f(axis.cross(n).normalize(),1);
        }
        var t=new Vector3f(e1).mul(d2.y).sub(new Vector3f(e2).mul(d1.y)).div(det);
        var bitangent=new Vector3f(e2).mul(d1.x).sub(new Vector3f(e1).mul(d2.x)).div(det);
        t.sub(new Vector3f(n).mul(n.dot(t))).normalize();
        return new Vector4f(t,new Vector3f(n).cross(t).dot(bitangent)<0?-1:1);
    }
}
