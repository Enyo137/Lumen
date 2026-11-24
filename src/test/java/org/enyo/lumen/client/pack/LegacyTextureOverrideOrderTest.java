package org.enyo.lumen.client.pack;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LegacyTextureOverrideOrderTest {
    private static NativeShaderPack.Pass pass(String name,String... outputs){return new NativeShaderPack.Pass(name,"v","f",List.of(outputs),Map.of(),null,"composite");}
    @Test void colortexOverridesStopOnceAnEarlierPassWritesTheBuffer(){
        // Bliss: texture.composite.colortex6=blueNoise.png, composite7 writes colortex6, composite8-10 read the bloom.
        assertFalse(LegacyPostPrograms.overridden(List.of(pass("composite","colortex3")),"colortex6","sampler2D"));
        assertTrue(LegacyPostPrograms.overridden(List.of(pass("composite","colortex3"),pass("composite7","colortex6")),"colortex6","sampler2D"));
        assertTrue(LegacyPostPrograms.overridden(List.of(pass("composite7","colortex6")),"gaux3","sampler2D"));
        // Non-buffer samplers and the synthetic scene copy never disable an override.
        assertFalse(LegacyPostPrograms.overridden(List.of(pass("composite7","colortex6")),"noisetex","sampler2D"));
        assertFalse(LegacyPostPrograms.overridden(List.of(pass("legacyScene","colortex0")),"colortex0","sampler2D"));
        // Photon: a 3D noise texture bound under a written buffer's name stays bound.
        assertFalse(LegacyPostPrograms.overridden(List.of(pass("deferred","colortex0")),"colortex0","sampler3D"));
    }
}
