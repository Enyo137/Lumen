package org.enyo.lumen.client.render;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Sodium 0.9.3 subtracts u_CameraOffset in its terrain shader; 0.9.2 folds it into u_RegionOffset. */
class SodiumCameraOffsetTest {
    private static final String SODIUM_092 = """
            #version 330
            void main() {
                _vert_init();
                vec3 translation = u_RegionOffset + _get_draw_translation(_draw_id);
                vec3 position = _vert_position + translation;
                gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(position, 1.0);
            }
            """;
    private static final String SODIUM_093 = SODIUM_092.replace("_vert_position + translation;", "(_vert_position + translation) - u_CameraOffset;");

    @Test void terrainPositionMatchesEachSodiumVersion() {
        String old = TerrainProgram.adaptVertex(SODIUM_092, true);
        assertTrue(old.contains("* 16.0;"), old);
        assertFalse(old.contains("- u_CameraOffset;\nLumenTerrainUV"), old);

        String current = TerrainProgram.adaptVertex(SODIUM_093, true);
        assertTrue(current.contains("* 16.0 - u_CameraOffset;"), current);
    }

    @Test void vegetationRejectionMatchesEachSodiumVersion() {
        int previous = VegetationOptions.distance;
        try {
            VegetationOptions.distance = 96;
            assertFalse(VegetationCulling.nativeVertex(SODIUM_092).contains("_get_draw_translation(_draw_id) - u_CameraOffset)"));
            assertTrue(VegetationCulling.nativeVertex(SODIUM_093).contains("_get_draw_translation(_draw_id) - u_CameraOffset)"));
        } finally {
            VegetationOptions.distance = previous;
        }
    }
}
