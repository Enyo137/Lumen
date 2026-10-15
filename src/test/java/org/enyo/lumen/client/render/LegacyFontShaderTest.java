package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegacyFontShaderTest {
    @Test void biasedGlyphSamplingCompilesForColorAndGrayscaleFonts() throws Exception {
        String source="#version 450\nuniform sampler2D Sampler0;in vec2 uv;layout(location=0) out vec4 color;void main(){color=texture(Sampler0,uv,-4.0)+texture(Sampler0,uv);}";
        for(boolean grayscale:new boolean[]{false,true}){
            String adapted=LegacyFontShader.decorate(source);
            if(grayscale)adapted=adapted.replace("#version 450","#version 450\n#define IS_GRAYSCALE");
            assertTrue(adapted.contains("lumen_fontTexture(uv,-4.0)"));
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("glyph bias",adapted,com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT)){assertNotNull(compiled);}
        }
    }
}
