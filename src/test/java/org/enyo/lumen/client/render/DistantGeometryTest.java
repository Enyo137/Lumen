package org.enyo.lumen.client.render;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DistantGeometryTest {
    @Test void rejectsNonFinitePositionsAndInexactMaterialIds(){
        assertThrows(IllegalArgumentException.class,()->new DistantGeometry.Vertex(Double.NaN,0,0,0,0,0));
        assertThrows(IllegalArgumentException.class,()->new DistantGeometry.Vertex(0,0,0,0,0x1000000,0));
        assertThrows(IllegalArgumentException.class,()->new DistantGeometry.Vertex(0,0,0,0,0,-1));
    }
    @Test void providersHaveExplicitRegistrationLifetime()throws Exception{
        DistantGeometry.Provider provider=(world,camera)->List.of();
        try(var registration=DistantGeometry.register(provider)){
            assertThrows(IllegalArgumentException.class,()->DistantGeometry.register(provider));
        }
        try(var registration=DistantGeometry.register(provider)){assertTrue(DistantGeometry.collect(null,null).isEmpty());}
    }
}
