package org.enyo.lumen.client.render;

import org.joml.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BakedTangentsTest {
    private final Vector3f a=new Vector3f(), b=new Vector3f(1,0,0), c=new Vector3f(0,1,0);
    @Test void mirroredUvsReverseHandedness() {
        var regular=BakedTangents.bake(a,b,c,new Vector2f(),new Vector2f(1,0),new Vector2f(0,1));
        var mirrored=BakedTangents.bake(a,b,c,new Vector2f(),new Vector2f(-1,0),new Vector2f(0,1));
        assertEquals(1,regular.x,1e-6);assertEquals(1,regular.w);
        assertEquals(-1,mirrored.x,1e-6);assertEquals(-1,mirrored.w);
    }
    @Test void rotatedUvsRotateTangent() {
        var tangent=BakedTangents.bake(a,b,c,new Vector2f(),new Vector2f(0,1),new Vector2f(-1,0));
        assertEquals(0,tangent.x,1e-6);assertEquals(-1,tangent.y,1e-6);assertEquals(1,tangent.w);
    }
    @Test void degenerateUvsProduceFiniteOrthogonalBasis() {
        var tangent=BakedTangents.bake(a,b,c,new Vector2f(),new Vector2f(),new Vector2f());
        assertTrue(Float.isFinite(tangent.x)&&Float.isFinite(tangent.y)&&Float.isFinite(tangent.z));
        assertEquals(1,new Vector3f(tangent.x,tangent.y,tangent.z).length(),1e-6);assertEquals(0,tangent.z,1e-6);
    }
}
