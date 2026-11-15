package org.enyo.lumen.client.render;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PackShaderWrapperTest {
    private static final String PACK_ITEM = """
            #version 330
            #moj_import <minecraft:light.glsl>
            in vec3 Position;
            layout(location = 1) in vec4 Color;
            in vec2 UV0;
            in ivec2 UV1;
            in ivec2 UV2;
            in vec3 Normal;
            out vec4 vertexColor;
            out vec3 vertexPosition;
            void main() {
                gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
                vertexColor = Color;
                vertexPosition = Position;
            }
            """;
    private static final String INPUTS = """
            layout(location = 0) in vec3 Position;
            void lumen_crowdInputs(out vec3 position, out vec4 color, out vec2 uv0, out ivec2 overlay, out ivec2 light, out vec3 normal) { position = Position; }
            """;

    @Test void vertexInputsBecomeGlobalsFedByLumen() {
        String wrapped = PackShaderWrapper.wrapVertex(PACK_ITEM, INPUTS);
        assertTrue(wrapped.startsWith("#version 330\n#define main lumen_pack_main\n#define Position lumen_vanillaPosition\n"), wrapped);
        // Declarations lose 'in' (and their layout) and become globals of the declared type.
        assertTrue(wrapped.contains("\nvec3 Position;\nvec4 Color;\nvec2 UV0;\nivec2 UV1;\nivec2 UV2;\nvec3 Normal;\n"), wrapped);
        assertFalse(wrapped.contains("in vec4 Color"), wrapped);
        // After the pack: definitions undone, Lumen's inputs, then main fills every declared global.
        int undef = wrapped.indexOf("#undef Position");
        assertTrue(undef > wrapped.indexOf("vertexPosition = Position;"), wrapped);
        assertTrue(wrapped.indexOf("layout(location = 0) in vec3 Position;") > undef, wrapped);
        assertTrue(wrapped.contains("lumen_vanillaColor = vec4(lumen_color);"), wrapped);
        assertTrue(wrapped.contains("lumen_vanillaUV1 = ivec2(lumen_overlay);"), wrapped);
        assertTrue(wrapped.contains("lumen_vanillaUV2 = ivec2(lumen_light);"), wrapped);
        assertTrue(wrapped.trim().endsWith("lumen_pack_main();\n}"), wrapped);
    }

    @Test void onlyDeclaredInputsAreFilled() {
        String glint = "#version 330\nin vec3 Position;\nin vec2 UV0;\nvoid main() { gl_Position = vec4(Position, 1.0); }\n";
        String wrapped = PackShaderWrapper.wrapVertex(glint, INPUTS);
        assertTrue(wrapped.contains("lumen_vanillaUV0 = vec2(lumen_uv0);"));
        assertFalse(wrapped.contains("lumen_vanillaNormal ="));
    }

    @Test void fragmentPrologueRunsBeforeThePacksMain() {
        String wrapped = PackShaderWrapper.wrapFragment("#version 330\nout vec4 fragColor;\nvoid main() { fragColor = vec4(1); }\n",
                "uniform sampler2D LumenPlayerDepth;\n", "    if (gl_FragCoord.z < 0.0) discard;");
        assertTrue(wrapped.startsWith("#version 330\n#define main lumen_pack_main\n"));
        assertTrue(wrapped.indexOf("discard;") < wrapped.lastIndexOf("lumen_pack_main();"));
        assertTrue(wrapped.indexOf("#undef main") < wrapped.indexOf("void main() {\n"));
    }
}
