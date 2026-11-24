package org.enyo.lumen.client.pack;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class StandardMacrosTest {
    @Test void versionUsesIrisEncoding(){
        String version=StandardMacros.minecraftVersion();
        assertTrue(version.matches("\\d{6}"),version);
        assertTrue(StandardMacros.header().contains("#define MC_VERSION "+version+"\n"));
    }
    @Test void vendorAndRendererComeFromTheVulkanDevice(){
        assertEquals("MC_GL_VENDOR_NVIDIA",StandardMacros.vendor("NVIDIA"));
        assertEquals("MC_GL_VENDOR_AMD",StandardMacros.vendor("AMD"));
        assertEquals("MC_GL_VENDOR_INTEL",StandardMacros.vendor("INTEL"));
        assertEquals("MC_GL_VENDOR_OTHER",StandardMacros.vendor("0x1af4"));
        assertEquals("MC_GL_RENDERER_GEFORCE",StandardMacros.renderer("NVIDIA GeForce RTX 4080"));
        assertEquals("MC_GL_RENDERER_QUADRO",StandardMacros.renderer("NVIDIA RTX A4000"));
        assertEquals("MC_GL_RENDERER_RADEON",StandardMacros.renderer("AMD Radeon RX 7900 XTX"));
        assertEquals("MC_GL_RENDERER_INTEL",StandardMacros.renderer("Intel(R) Arc(TM) A770 Graphics"));
        assertEquals("MC_GL_RENDERER_GALLIUM",StandardMacros.renderer("llvmpipe (LLVM 17.0.6, 256 bits)"));
        assertEquals("MC_GL_RENDERER_OTHER",StandardMacros.renderer(""));
    }
    @Test void supportedExtensionDirectivesSurviveOnlyInActiveBranches()throws Exception{
        String source="#version 330\n#extension GL_ARB_shader_texture_lod : require\n#extension GL_EXT_gpu_shader4 : enable\n"
            +"#ifdef MC_GL_ARB_gpu_shader5\n#extension GL_ARB_gpu_shader5 : enable\n#endif\n#if 0\n#extension GL_ARB_texture_gather : enable\n#endif\n"
            +"void main(){gl_FragColor=vec4(1);}";
        var program=LegacyShaderCompiler.translate("extensions.fsh",source,LegacyShaderCompiler.Stage.FRAGMENT);
        String translated=program.source();
        assertTrue(translated.contains("#extension GL_ARB_shader_texture_lod : enable"),translated);
        assertTrue(translated.contains("#extension GL_ARB_gpu_shader5 : enable"),translated);
        assertFalse(translated.contains("GL_EXT_gpu_shader4"),"unsupported extensions are dropped");
        assertFalse(translated.contains("GL_ARB_texture_gather"),"inactive branches are dropped");
        assertFalse(translated.contains("lumen_extension"));
        assertTrue(translated.indexOf("#extension")>translated.indexOf("#version"));
        LegacyShaderCompilerTest.compile("extensions",translated,LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @Test void connectedTexturesFollowContinuityAndInlineGlintStaysOffOn262(){
        // No Continuity in the unit-test runtime.
        assertFalse(StandardMacros.header().contains("IRIS_HAS_CONNECTED_TEXTURES"));
        System.setProperty("lumen.connectedTexturesMacros","true");
        try{assertTrue(StandardMacros.header().contains("#define IRIS_HAS_CONNECTED_TEXTURES 1\n"));}
        finally{System.clearProperty("lumen.connectedTexturesMacros");}
        // 26.2 has only the separate GLINT pass; packs must keep using gbuffers_armor_glint.
        assertFalse(StandardMacros.header().contains("IRIS_INLINE_GLINT"));
        assertTrue(StandardMacros.header().contains("#define IRIS_TAG_SUPPORT 2\n"));
        assertTrue(StandardMacros.header().contains("#define IRIS_HAS_TRANSLUCENCY_SORTING 1\n"));
    }
}
