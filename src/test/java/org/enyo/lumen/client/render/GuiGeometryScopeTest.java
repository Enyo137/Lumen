package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuiGeometryScopeTest {
    @Test void guiDropsWorldProvenanceAndNeverTagsPreviewSubmissions(){
        GeometryHooks.push(GeometryStage.HAND);
        GeometryHooks.beginGui();
        try{
            assertTrue(GeometryHooks.guiRendering());assertNull(GeometryHooks.current());
            GeometryHooks.push(GeometryStage.ENTITY);
            for(var stage:GeometryStage.values())assertFalse(GeometryHooks.active(stage));
            assertFalse(GeometryHooks.hasSubmissions());
        }finally{GeometryHooks.endGui();}
        assertFalse(GeometryHooks.guiRendering());assertNull(GeometryHooks.current());
        var previous=GeometryHooks.push(GeometryStage.BLOCK_ENTITY);
        try{assertEquals(GeometryStage.BLOCK_ENTITY,GeometryHooks.current());}finally{GeometryHooks.restore(previous);}
    }
}
