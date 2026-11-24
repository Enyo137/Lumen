package org.enyo.lumen.client.pack;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IrisFeaturesTest {
    @Test void supportedOptionalFlagsBecomeIrisMacros(){
        // Complementary's declaration: FADE_VARIABLE is not implemented, so it stays undefined.
        String macros=IrisFeatures.macros(Map.of("iris.features.optional","CUSTOM_IMAGES SSBO BLOCK_EMISSION_ATTRIBUTE FADE_VARIABLE ENTITY_TRANSLUCENT"));
        assertEquals("#define IRIS_FEATURE_CUSTOM_IMAGES\n#define IRIS_FEATURE_SSBO\n#define IRIS_FEATURE_BLOCK_EMISSION_ATTRIBUTE\n#define IRIS_FEATURE_ENTITY_TRANSLUCENT\n",macros);
    }
    @Test void requiredFlagsOnlyBlockWhenUnsupported(){
        // RenderPearl's required set is fully implemented.
        assertEquals(List.of(),IrisFeatures.missingRequired(Map.of("iris.features.required",
            "BLOCK_EMISSION_ATTRIBUTE COMPUTE_SHADERS CUSTOM_IMAGES ENTITY_TRANSLUCENT PER_BUFFER_BLENDING SEPARATE_HARDWARE_SAMPLERS SSBO")));
        assertEquals(List.of("FADE_VARIABLE","REVERSED_CULLING"),IrisFeatures.missingRequired(Map.of("iris.features.required","fade_variable SSBO REVERSED_CULLING")));
        // Required flags are checked, not defined; only optional ones become macros.
        assertEquals("",IrisFeatures.macros(Map.of("iris.features.required","SSBO")));
    }
    @Test void tessellationAcceptsBothSpellingsWithoutADevice(){
        assertEquals("#define IRIS_FEATURE_TESSELATION_SHADERS\n#define IRIS_FEATURE_TESSELLATION_SHADERS\n",
            IrisFeatures.macros(Map.of("iris.features.optional","TESSELATION_SHADERS TESSELLATION_SHADERS")));
    }
    @Test void noDeclarationMeansNoMacrosOrBlockers(){
        assertEquals("",IrisFeatures.macros(Map.of()));
        assertEquals(List.of(),IrisFeatures.missingRequired(Map.of("iris.features.required","  ")));
    }
}
