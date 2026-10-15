package org.enyo.lumen.client.pack;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LegacyResourcesTest {
    @Test void derivedProgramConditionsUseTheSelectedShadersSettings()throws Exception{
        var files=Map.of("shaders.properties","program.deferred.enabled=INDIRECT_LIGHTING\nimage.extra=none RED R8 UNSIGNED_BYTE false false OTHER_PROGRAM_SIZE\n");
        ShaderPackRepository.SourceReader reader=path->{String value=files.get(path);if(value==null)throw new java.io.FileNotFoundException(path);return value.getBytes(java.nio.charset.StandardCharsets.UTF_8);};
        String settings="#version 450\n#define AO_MODE 2\n#if AO_MODE == 2 || defined RSM\n#define INDIRECT_LIGHTING\n#endif\n";
        var selected=LegacyResources.properties(reader,Map.of("AO_MODE","2","OTHER_PROGRAM_SIZE","32"),"minecraft:overworld","shaders.properties",settings);
        assertEquals("true",selected.get("program.deferred.enabled"));
        assertTrue(selected.get("image.extra").endsWith("32"));
        assertEquals("false",LegacyResources.properties(reader,Map.of("AO_MODE","0"),"minecraft:overworld","shaders.properties",settings.replace("AO_MODE 2","AO_MODE 0")).get("program.deferred.enabled"));
    }
    @Test void textureOverridesMatchStageAndDimension(){
        String volume="volume.dat TEXTURE_3D R8 4 2 2 RED UNSIGNED_BYTE";
        var pack=new LegacyPack(Map.of(),Map.of("texture.deferred.colortex6","flat.png","texture.deferred.colortex6.1",volume,"texture.gbuffers.normals","normal.png"),Map.of(),Map.of(),Map.of(),List.of());
        assertEquals(volume,LegacyTextureInputs.override(pack,"deferred3","colortex6","sampler3D"));assertEquals("flat.png",LegacyTextureInputs.override(pack,"deferred3","colortex6","sampler2D"));
        assertEquals("normal.png",LegacyTextureInputs.override(pack,"shadow","normals","sampler2D"));assertNull(LegacyTextureInputs.override(pack,"composite","colortex6","sampler3D"));
    }
    @Test void rawRgbHalfVolumePromotesAlphaWithoutChangingSamples()throws Exception{
        byte[] rgb={0,0x3c,0,0x38,0,0x34};var textures=new HashMap<String,NativeShaderPack.Texture>();
        var input=LegacyTextureInputs.load("volume","volume.dat TEXTURE_3D RGB16F 1 1 1 RGB HALF_FLOAT",path->rgb,textures);
        var texture=textures.get("volume");assertEquals("texture:volume",input.source());assertEquals("RGBA16_FLOAT",texture.raw().format());assertEquals(3,texture.raw().dimensions());
        assertArrayEquals(new byte[]{0,0x3c,0,0x38,0,0x34,0,0x3c},texture.png());assertArrayEquals(new byte[]{0,0x3c,0,0x38,0,0x34},rgb);
        assertThrows(java.io.IOException.class,()->LegacyTextureInputs.load("bad","volume.dat TEXTURE_3D RGB16F 2 1 1 RGB HALF_FLOAT",path->rgb,textures));
    }
    @Test void imageDimensionsFormatsAndAbsentSamplerArePreserved()throws Exception{
        var properties=Map.of("image.blocks","texBlocks RG_INTEGER RG32UI UNSIGNED_INT false false 2048","image.lights","texLights RGBA RGBA16F HALF_FLOAT false false 32 2","image.voxels","none RED_INTEGER R16UI UNSIGNED_SHORT true false 16 16 1");
        var images=LegacyResources.images(properties,Map.of());
        assertEquals(1,images.get("blocks").dimensions());assertEquals("RG32_UINT",images.get("blocks").format());
        assertEquals(2,images.get("lights").dimensions());assertEquals(2,images.get("lights").height());
        assertEquals(3,images.get("voxels").dimensions());assertEquals("R16_UINT",images.get("voxels").format());
        assertEquals(Map.of("texBlocks","blocks","texLights","lights"),LegacyResources.samplers(properties));
        assertThrows(java.io.IOException.class,()->LegacyResources.images(Map.of("image.bad","none RED R8UI BYTE true false 0"),Map.of()));
    }
    @Test void propertiesPreserveOptionsWhileSelectingOneImageBranch()throws Exception{
        var files=Map.of("lib/common.glsl","#define VX_SUPPORT\n#define SIZE 128 //[128 192]\n","shaders.properties","screen=SIZE\nprofile.LOW=SIZE=128\n#ifdef VX_SUPPORT\n#if SIZE == 128\nimage.voxel=vox red_integer r8ui unsigned_int true false 128 64 128\n#else\nimage.voxel=vox red_integer r8ui unsigned_int true false 192 96 192\n#endif\n#endif\n");
        ShaderPackRepository.SourceReader reader=path->{String value=files.get(path);if(value==null)throw new java.io.FileNotFoundException(path);return value.getBytes(java.nio.charset.StandardCharsets.UTF_8);};
        var selected=LegacyResources.properties(reader,Map.of("SIZE","192"),"minecraft:overworld");
        assertEquals("SIZE=128",selected.get("profile.LOW"));assertEquals("SIZE",selected.get("screen"));
        var image=LegacyResources.images(selected,Map.of()).get("voxel");assertEquals(192,image.width());assertEquals(96,image.height());assertTrue(image.clearEachFrame());assertFalse(image.persistent());
    }
    @Test void solasVoxelVolumesMatchSelectedProfile()throws Exception{
        var root=Path.of(System.getProperty("user.home"),"Downloads","Solas Shader V3.7b");org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(root));
        var repository=new ShaderPackRepository(root.getParent());var pack=repository.load(root.getFileName().toString());
        var low=repository.load(root.getFileName().toString(),pack.profiles().get("LOW"));
        assertEquals(128,low.images().get("voxel_img").width());assertEquals(64,low.images().get("voxel_img").height());
        assertTrue(low.images().get("voxel_img").geometryWrites());assertTrue(low.images().get("floodfill_img").persistent());
    }
}
