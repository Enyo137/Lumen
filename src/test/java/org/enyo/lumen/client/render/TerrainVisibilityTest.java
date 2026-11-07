package org.enyo.lumen.client.render;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TerrainVisibilityTest {
    @Test void everyVisibilityInputInvalidatesDelayedResults() {
        var cache=new TerrainVisibility();var matrix=new Matrix4f();Object world=new Object();
        long epoch=cache.update(world,matrix,0,0,0,1,1280,720);
        for(int i=0;i<3;i++)assertEquals(epoch,cache.update(world,matrix,0,0,0,1,1280,720));
        assertTrue(cache.stable());assertTrue(TerrainVisibility.hidden(epoch,cache.epoch(),true));
        assertFalse(TerrainVisibility.hidden(epoch,cache.epoch(),false));
        assertNotEquals(epoch,cache.update(world,matrix,0.001,0,0,1,1280,720));
        assertFalse(cache.stable());assertFalse(TerrainVisibility.hidden(epoch,cache.epoch(),true));
        epoch=cache.epoch();assertNotEquals(epoch,cache.update(world,matrix,0.001,0,0,2,1280,720));
        epoch=cache.epoch();assertNotEquals(epoch,cache.update(world,matrix,0.001,0,0,2,640,360));
        epoch=cache.epoch();assertNotEquals(epoch,cache.update(new Object(),matrix,0.001,0,0,2,640,360));
        epoch=cache.epoch();assertNotEquals(epoch,cache.update(world,new Matrix4f().rotateY(0.01f),0.001,0,0,2,640,360));
    }
    @Test void nearPlaneIntersectionsAndInvalidProjectionsFailOpen() {
        var matrix=new Matrix4f();
        assertTrue(TerrainVisibility.beyondNearPlane(matrix,0,0,0,1,1,0.5f));
        assertFalse(TerrainVisibility.beyondNearPlane(matrix,0,0,0,1,1,1));
        assertFalse(TerrainVisibility.beyondNearPlane(new Matrix4f().zero(),0,0,0,1,1,1));
        assertFalse(TerrainVisibility.beyondNearPlane(new Matrix4f().m33(Float.NaN),0,0,0,1,1,1));
    }
}
