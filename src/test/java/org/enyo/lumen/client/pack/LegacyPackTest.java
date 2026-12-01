package org.enyo.lumen.client.pack;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class LegacyPackTest {
    @TempDir Path root;
    @Test void sharedIncludeOptionDiscoveryRetainsFirstDefinitionAndConstantChoices()throws Exception{
        Path shaders=root.resolve("discovery/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("shared.glsl"),"#define LEVEL 2 //[1 2 3]\nconst float SPEED = 0.5; //[0.5 1.0]\n");
        Files.writeString(shaders.resolve("final.vsh"),"#version 130\n#define LEVEL 1 //[1 2 3]\n#include \"shared.glsl\"\nvoid main(){gl_Position=ftransform();}");
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\n#include \"shared.glsl\"\nvoid main(){gl_FragColor=vec4(SPEED);}");
        var pack=new ShaderPackRepository(root).load("discovery");
        assertEquals("1",pack.optionValues().get("LEVEL"));
        assertEquals("0.5",pack.optionValues().get("SPEED"));
        assertEquals(List.of("0.5","1.0"),pack.legacy().choices().get("SPEED"));
        assertTrue(pack.legacy().programs().get("final.fsh").source().contains("SPEED = 0.5"));
    }
    @Test void depthSamplingPreservesSurfacesWhileTemporalColorStaysLinear()throws Exception{
        Path shaders=root.resolve("sampling/shaders");Files.createDirectories(shaders);
        String vertex="#version 130\nvoid main(){gl_Position=ftransform();}";
        String fragment="#version 130\nuniform sampler2D depthtex0,depthtex1,depthtex2,colortex5;\nvoid main(){gl_FragColor=texture2D(colortex5,vec2(0.5))+vec4(texture2D(depthtex0,vec2(0.5)).r+texture2D(depthtex1,vec2(0.5)).r+texture2D(depthtex2,vec2(0.5)).r);}";
        for(String name:List.of("final","gbuffers_terrain")){
            Files.writeString(shaders.resolve(name+".vsh"),vertex);Files.writeString(shaders.resolve(name+".fsh"),fragment);
        }
        var pack=new ShaderPackRepository(root).load("sampling");
        for(var inputs:List.of(pack.passes().getLast().inputs(),pack.legacy().stageInputs().get("gbuffers_terrain"))){
            for(String name:List.of("depthtex0","depthtex1","depthtex2"))assertFalse(inputs.get(name).linear(),name);
            assertTrue(inputs.get("colortex5").linear());
        }
    }
    @Test void fullscreenAlbedoAliasesSampleTheCurrentColorBuffer()throws Exception{
        Path shaders=root.resolve("fullscreen-aliases/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("final.vsh"),"#version 130\nvoid main(){gl_Position=ftransform();}");
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\nuniform sampler2D tex,gtexture,texture,colortex1,colortex2;\nvoid main(){gl_FragColor=texture2D(tex,vec2(0.5))+texture2D(gtexture,vec2(0.5))+texture2D(texture,vec2(0.5))+texture2D(colortex1,vec2(0.5))+texture2D(colortex2,vec2(0.5));}");
        var pack=new ShaderPackRepository(root).load("fullscreen-aliases");
        var inputs=pack.passes().getLast().inputs();assertEquals(5,inputs.size());
        assertEquals(List.of(1f,1f,1f,1f),pack.targets().get("colortex1").clear());
        assertEquals(List.of(0f,0f,0f,0f),pack.targets().get("colortex2").clear());
        for(String name:List.of("tex","gtexture","lumen_legacyTexture"))assertEquals("colortex0",inputs.get(name).source());
        assertEquals("BlockAtlas",LegacyProgramInputs.source("tex","sampler2D"));
    }
    @Test void legacyBufferDirectiveAliasesPreserveExposureHistoryAndPrecision()throws Exception{
        Path shaders=root.resolve("legacy-buffer-directives/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("final.vsh"),"#version 130\nvoid main(){gl_Position=ftransform();}");
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\nconst int gaux3Format=R16F;const bool gaux3Clear=false;const bool gaux4MipmapEnabled=true;uniform sampler2D gaux3,gaux4;void main(){gl_FragColor=texture2D(gaux3,vec2(0.5))+texture2D(gaux4,vec2(0.5));}");
        var pack=new ShaderPackRepository(root).load("legacy-buffer-directives");
        assertEquals("R16_FLOAT",pack.targets().get("colortex6").format());
        assertTrue(pack.targets().get("colortex6").persistent());assertTrue(pack.targets().get("colortex7").mipmaps());
        assertFalse(pack.legacy().programs().get("final.fsh").source().contains("gaux3Format"));
    }
    @Test void geometryAttachmentsBelongToIndividualPrograms()throws Exception{
        Path shaders=root.resolve("attachments/shaders");Files.createDirectories(shaders);
        String vertex="#version 130\nvoid main(){gl_Position=ftransform();}";
        for(String name:List.of("gbuffers_terrain","gbuffers_entities","gbuffers_hand","final"))Files.writeString(shaders.resolve(name+".vsh"),vertex);
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\nvoid main(){gl_FragColor=vec4(1);}");
        Files.writeString(shaders.resolve("gbuffers_terrain.fsh"),"#version 130\n/* RENDERTARGETS:0 */\nvoid main(){gl_FragColor=vec4(1);}");
        Files.writeString(shaders.resolve("gbuffers_entities.fsh"),"#version 130\n/* RENDERTARGETS:1,2,3,4,5 */\nvoid main(){gl_FragData[0]=vec4(1);}");
        Files.writeString(shaders.resolve("gbuffers_hand.fsh"),"#version 130\n/* RENDERTARGETS:6,7,8,9,10 */\nvoid main(){gl_FragData[0]=vec4(1);}");
        var pack=new ShaderPackRepository(root).load("attachments");
        assertTrue(pack.legacy().runtimeBlockers().isEmpty(),pack.legacy().runtimeBlockers().toString());
        assertEquals(List.of("colortex1","colortex2","colortex3","colortex4","colortex5"),pack.geometry().get("entity").outputs());
        assertEquals(List.of("colortex6","colortex7","colortex8","colortex9","colortex10"),pack.geometry().get("hand").outputs());
    }
    @Test void decimalChoicesSurviveNormalizedDimensionOverrides()throws Exception{
        Path shaders=root.resolve("decimal/shaders");Files.createDirectories(shaders.resolve("world-1"));
        String fragment="#version 130\n#define FREQUENCY 1.50 //[0.50 1.00 1.50 2.00]\nvoid main(){gl_FragColor=vec4(FREQUENCY);}";
        Files.writeString(shaders.resolve("final.vsh"),"#version 130\nvoid main(){gl_Position=ftransform();}");
        Files.writeString(shaders.resolve("final.fsh"),fragment);Files.writeString(shaders.resolve("world-1/final.fsh"),fragment);
        Files.copy(shaders.resolve("final.vsh"),shaders.resolve("world-1/final.vsh"));
        var repository=new ShaderPackRepository(root);var overworld=repository.load("decimal");
        assertEquals("1.5",overworld.optionValues().get("FREQUENCY"));
        assertEquals(List.of("0.5","1.0","1.5","2.0"),overworld.legacy().choices().get("FREQUENCY"));
        var nether=repository.load("decimal",overworld.optionValues(),"minecraft:the_nether");
        assertEquals("1.5",nether.optionValues().get("FREQUENCY"));
        assertThrows(java.io.IOException.class,()->repository.load("decimal",Map.of("FREQUENCY","1.25"),"minecraft:the_nether"));
    }
    @Test void dimensionOverridesRetainIncludeRootsAndUseSeparateCacheEntries()throws Exception{
        Path shaders=root.resolve("dimensions/shaders");Files.createDirectories(shaders.resolve("world-1"));Files.createDirectories(shaders.resolve("world1"));
        String vertex="#version 130\nvoid main(){gl_Position=ftransform();}";
        Files.writeString(shaders.resolve("final.vsh"),vertex);Files.writeString(shaders.resolve("final.fsh"),"#version 130\nvoid main(){gl_FragColor=vec4(0.1);}");
        Files.writeString(shaders.resolve("world-1/final.vsh"),vertex);Files.writeString(shaders.resolve("world1/final.vsh"),vertex);
        Files.writeString(shaders.resolve("composite.vsh"),vertex);
        Files.writeString(shaders.resolve("composite.fsh"),"#version 130\nvoid main(){gl_FragColor=vec4(0.2);}");
        Files.writeString(shaders.resolve("shared.glsl"),"const float originalRoot=0.75;\n");
        Files.writeString(shaders.resolve("world-1/final.fsh"),"#version 130\n#include \"/shared.glsl\"\nvoid main(){gl_FragColor=vec4(originalRoot);}");
        Files.writeString(shaders.resolve("world1/local.glsl"),"const float endValue=0.25;\n");
        Files.writeString(shaders.resolve("world1/final.fsh"),"#version 130\n#include \"local.glsl\"\nvoid main(){gl_FragColor=vec4(endValue);}");
        Files.writeString(shaders.resolve("shaders.properties"),"#ifdef NETHER\ntexture.noise=nether.png\n#else\ntexture.noise=normal.png\n#endif\nprogram.world-1/composite.enabled=false\n");
        var repository=new ShaderPackRepository(root);var overworld=repository.load("dimensions");var nether=repository.load("dimensions",Map.of(),"minecraft:the_nether");var end=repository.load("dimensions",Map.of(),"minecraft:the_end");
        assertNotSame(overworld,nether);assertSame(nether,repository.load("dimensions",Map.of(),"minecraft:the_nether"));
        assertTrue(overworld.legacy().programs().containsKey("composite.fsh"));
        assertFalse(nether.legacy().programs().containsKey("composite.fsh"),"Dimension programs must not inherit root programs");
        assertFalse(end.legacy().programs().containsKey("composite.fsh"));
        assertTrue(nether.legacy().programs().get("final.fsh").source().contains("originalRoot"));assertTrue(end.legacy().programs().get("final.fsh").source().contains("endValue"));
        assertEquals("nether.png",nether.legacy().properties().get("texture.noise"));assertEquals("normal.png",overworld.legacy().properties().get("texture.noise"));
        assertEquals("false",nether.legacy().properties().get("program.composite.enabled"));assertNull(overworld.legacy().properties().get("program.composite.enabled"));
    }
    @Test void conditionalScreensProfilesAndStageTextureOverridesRespectPreprocessingAndSuffixes()throws Exception{
        Path shaders=root.resolve("conditional-ui/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("final.vsh"),"#version 130\nvoid main(){gl_Position=ftransform();}");
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\n#define QUALITY 1 //[1 2]\nvoid main(){gl_FragColor=vec4(QUALITY);}");
        Files.writeString(shaders.resolve("shaders.properties"),"""
                #ifdef NETHER
                screen=NETHER_ONLY
                profile.HIGH=QUALITY=2
                #else
                screen=QUALITY
                profile.LOW=QUALITY=1
                #endif
                texture.composite.customTex=custom.png
                texture.gbuffers.shadowTex=shadow.png
                """);
        var pack=new ShaderPackRepository(root).load("conditional-ui");
        assertEquals(List.of("QUALITY"),pack.legacy().screens().get(""));
        assertTrue(pack.profiles().containsKey("LOW"));
        assertFalse(pack.profiles().containsKey("HIGH"));
        assertEquals("custom.png",LegacyTextureInputs.override(pack.legacy(),"composite1_a","customTex","sampler2D"));
        assertEquals("shadow.png",LegacyTextureInputs.override(pack.legacy(),"shadow_solid","shadowTex","sampler2D"));
        assertTrue(LegacyShaderCompiler.FULLSCREEN_PROGRAM.matcher("shadowcomp1.fsh").matches());
        assertTrue(LegacyShaderCompiler.FULLSCREEN_PROGRAM.matcher("setup.fsh").matches());
    }
    @Test void nestedZipWithoutRootFinalAndNormalizedAbsoluteIncludesLoad()throws Exception{
        Path zip=root.resolve("nested.zip");
        try(var out=new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))){
            var files=Map.of(
                    "__MACOSX/Wrapper/shaders/._final.fsh","appledouble",
                    "Wrapper/shaders/lib/common.glsl","const float K = 0.5;\n",
                    "Wrapper/shaders/world0/final.vsh","#version 130\nvoid main(){gl_Position=ftransform();}",
                    "Wrapper/shaders/world0/final.fsh","#version 130\n#include \"/lib/sub/../common.glsl\"\nvoid main(){gl_FragColor=vec4(K);}"
            );
            for(var e:files.entrySet()){out.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));out.write(e.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));out.closeEntry();}
        }
        var pack=new ShaderPackRepository(root).load("nested.zip");
        assertTrue(pack.legacy().programs().get("final.fsh").source().contains("const float K = 0.5;"));
    }
    @Test void originalPassFamiliesAreAssignedToTheirFrameStages(){
        assertEquals("prepare",LegacyPostPrograms.stage("prepare12"));assertEquals("shadow",LegacyPostPrograms.stage("shadowcomp"));
        assertEquals("deferred",LegacyPostPrograms.stage("deferred3"));assertEquals("post",LegacyPostPrograms.stage("composite15"));assertEquals("post",LegacyPostPrograms.stage("final"));
    }
    @Test void dimensionsWithoutOverridesUseWorldZeroProgramSet()throws Exception{
        Path shaders=root.resolve("base-dimension/shaders");Files.createDirectories(shaders.resolve("world0"));
        String vertex="#version 130\nvoid main(){gl_Position=ftransform();}";
        Files.writeString(shaders.resolve("world0/final.vsh"),vertex);
        Files.writeString(shaders.resolve("world0/final.fsh"),"#version 130\nvoid main(){gl_FragColor=vec4(0.75);}");
        Files.writeString(shaders.resolve("final.vsh"),vertex);
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\nvoid main(){gl_FragColor=vec4(0.25);}");
        var repository=new ShaderPackRepository(root);
        for(String dimension:List.of("minecraft:overworld","minecraft:the_nether","minecraft:the_end","example:moon")){
            var pack=repository.load("base-dimension",Map.of(),dimension);
            assertTrue(pack.legacy().programs().get("final.fsh").source().contains("0.75"),dimension);
        }
    }
    @Test void enclosingFolderZipLoadsAndCacheNoticesShaderEdits()throws Exception {
        Path archive=root.resolve("original.zip");
        String vertex="#version 130\nvarying vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=ftransform();}";
        String fragment="#version 130\nvarying vec2 uv;void main(){gl_FragColor=vec4(uv,0,1);}";
        try(var zip=new java.util.zip.ZipOutputStream(Files.newOutputStream(archive))){
            for(var entry:Map.of("Pack/shaders/final.vsh",vertex,"Pack/shaders/final.fsh",fragment).entrySet()){
                zip.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));zip.write(entry.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
            }
        }
        var repository=new ShaderPackRepository(root);var pack=repository.load("original.zip");
        assertNotNull(pack.legacy());assertSame(pack,repository.load("original.zip"));
        repository.invalidate("original.zip");assertNotSame(pack,repository.load("original.zip"));
        Files.delete(archive);assertFalse(Files.exists(archive));
        Path shaders=root.resolve("edited/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("final.vsh"),vertex);Files.writeString(shaders.resolve("final.fsh"),fragment);
        var before=repository.load("edited");
        Files.writeString(shaders.resolve("final.fsh"),fragment.replace("vec4(uv,0,1)","vec4(uv,0.75,1)"));
        assertNotSame(before,repository.load("edited"));
    }
    @Test void includeCycleAndPathEscapeAreRejected()throws Exception {
        ShaderPackRepository.SourceReader cycle=path->("#version 130\n#include \"/final.fsh\"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(assertThrows(java.io.IOException.class,()->LegacyShaderCompiler.load(cycle,"final.fsh",LegacyShaderCompiler.Stage.FRAGMENT,Map.of())).getMessage().contains("cycle"));
        ShaderPackRepository.SourceReader escape=path->("#version 130\n#include \"../../outside.glsl\"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(assertThrows(java.io.IOException.class,()->LegacyShaderCompiler.load(escape,"final.fsh",LegacyShaderCompiler.Stage.FRAGMENT,Map.of())).getMessage().contains("Invalid shader path"));
    }
    @Test void originalFullscreenPackBuildsAndCompilesVulkanPassGraph()throws Exception{
        Path shaders=root.resolve("original/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("final.vsh"),"#version 130\nvarying vec2 texcoord;void main(){texcoord=gl_MultiTexCoord0.xy;gl_Position=ftransform();}");
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\nuniform sampler2D colortex0; uniform float viewWidth;varying vec2 texcoord;void main(){gl_FragColor=texture2D(colortex0,texcoord)*vec4(1,1,viewWidth/64,1);}");
        var pack=new ShaderPackRepository(root).load("original");
        assertNotNull(pack.legacy());assertTrue(pack.legacy().runtimeBlockers().isEmpty());assertEquals(2,pack.passes().size());
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler()){
            for(var pass:pack.passes())try(var v=compiler.createIntermediary(pass.name()+".vsh",pass.vertexSource(),com.mojang.blaze3d.shaders.ShaderType.VERTEX);var f=compiler.createIntermediary(pass.name()+".fsh",pass.fragmentSource(),com.mojang.blaze3d.shaders.ShaderType.FRAGMENT)){
                assertEquals(v.outputs().size(),f.inputs().size());
            }
        }
    }
    @Test void irisOptionDefinitionsAndProfileInheritanceChangeOriginalSource()throws Exception{
        Path shaders=root.resolve("options/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("shaders.properties"),"screen=GAIN ENABLE\nprofile.LOW=!ENABLE GAIN=1 shadowMapResolution=1024\nprofile.HIGH=profile.LOW ENABLE GAIN=2\n");
        Files.writeString(shaders.resolve("final.vsh"),"#version 130\nvarying vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=ftransform();}");
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\n#define GAIN 2 //[1 2 3]\n#define ENABLE\nconst int shadowMapResolution=2048; //[1024 2048]\nvarying vec2 uv;uniform sampler2D colortex0;void main(){gl_FragColor=texture2D(colortex0,uv)*GAIN;}");
        var repository=new ShaderPackRepository(root);var pack=repository.load("options");
        assertEquals("1",pack.profiles().get("HIGH").get("ENABLE"));assertEquals("1024",pack.profiles().get("HIGH").get("shadowMapResolution"));
        var low=repository.load("options",pack.profiles().get("LOW"));assertEquals("0",low.optionValues().get("ENABLE"));
        assertTrue(java.util.regex.Pattern.compile("\\bshadowMapResolution\\s*=\\s*1024\\s*;").matcher(low.legacy().programs().get("final.fsh").source()).find());
        assertThrows(java.io.IOException.class,()->repository.load("options",Map.of("GAIN","1.5")));
    }
    @Test void bufferFormatsPersistentHistoryAndMipsRespectActiveDirectives()throws Exception{
        Path shaders=root.resolve("buffers/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("final.vsh"),"#version 130\nvarying vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=ftransform();}");
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\n/* const int colortex0Format = R11F_G11F_B10F; */\n#if 0\n/* const int colortex0Format = WRONG; */\n#endif\nconst bool colortex0MipmapEnabled=true;\nconst bool colortex2Clear=false;\nuniform sampler2D colortex0;varying vec2 uv;void main(){gl_FragColor=texture2D(colortex0,uv);}");
        var pack=new ShaderPackRepository(root).load("buffers");
        assertEquals("RG11B10_FLOAT",pack.targets().get("colortex0").format());assertTrue(pack.targets().get("colortex0").mipmaps());assertTrue(pack.targets().get("colortex2").persistent());
    }
    @Test void disabledPassesAndTextureOverridesUseOriginalProperties()throws Exception{
        Path shaders=root.resolve("resources/shaders");Files.createDirectories(shaders.resolve("tex"));
        String vertex="#version 130\nvarying vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=ftransform();}";
        Files.writeString(shaders.resolve("final.vsh"),vertex);Files.writeString(shaders.resolve("composite.vsh"),vertex);
        Files.writeString(shaders.resolve("composite.fsh"),"#version 130\n#define EXTRA\nvoid main(){gl_FragColor=vec4(0);}");
        Files.writeString(shaders.resolve("final.fsh"),"#version 130\nuniform sampler2D noisetex;varying vec2 uv;void main(){gl_FragColor=texture2D(noisetex,uv);}");
        Files.writeString(shaders.resolve("shaders.properties"),"screen=EXTRA\nprogram.composite.enabled=EXTRA\ntexture.noise=tex/noise.png\n");
        Files.write(shaders.resolve("tex/noise.png"),java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII="));
        var pack=new ShaderPackRepository(root).load("resources",Map.of("EXTRA","0"));
        assertEquals(2,pack.passes().size());assertEquals(1,pack.textures().size());
        assertTrue(pack.passes().getLast().inputs().get("noisetex").source().startsWith("texture:"));
    }
    @Test void originalSolasIsRecognizedWithMenusProfilesAndHonestRuntimeRequirements()throws Exception{
        Path folder=Path.of(System.getProperty("user.home"),"Downloads","Solas Shader V3.7b");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(folder));
        var pack=new ShaderPackRepository(folder.getParent()).load(folder.getFileName().toString());
        assertNotNull(pack.legacy());assertTrue(pack.legacy().programs().size()>=40);assertTrue(pack.options().size()>100);
        assertEquals(4,pack.profiles().size());assertTrue(pack.legacy().screens().containsKey("WATER"));
        assertTrue(pack.legacy().runtimeBlockers().isEmpty(),pack.legacy().runtimeBlockers().toString());
        assertNotNull(pack.terrain());assertNotNull(pack.shadow());assertFalse(pack.geometry().isEmpty());assertFalse(pack.passes().isEmpty());
        assertFalse(pack.legacy().runtimeBlockers().stream().anyMatch(reason->reason.startsWith("geometry resources:")),pack.legacy().runtimeBlockers().toString());
        assertEquals("ShadowDepth",pack.legacy().stageInputs().get("gbuffers_terrain").get("shadowtex0").source());
        assertTrue(pack.legacy().stageInputs().get("gbuffers_terrain").get("noisetex").source().startsWith("texture:"));
        var low=new ShaderPackRepository(folder.getParent()).load(folder.getFileName().toString(),pack.profiles().get("LOW"));
        assertEquals("0",low.optionValues().get("REFRACTION"));
        assertTrue(low.legacy().programs().get("final.fsh").source().contains("shadowMapResolution = 1024"));
    }
    @Test void geometryOnlyBuffersAndStageOverridesSurviveResourcePlanning()throws Exception{
        Path shaders=root.resolve("geometry/shaders");Files.createDirectories(shaders.resolve("tex"));
        String vertex="#version 130\nvoid main(){gl_Position=ftransform();}";
        Files.writeString(shaders.resolve("final.vsh"),vertex);Files.writeString(shaders.resolve("final.fsh"),"#version 130\nuniform sampler2D colortex0;void main(){gl_FragColor=texture2D(colortex0,vec2(0));}");
        Files.writeString(shaders.resolve("gbuffers_terrain.vsh"),vertex);
        Files.writeString(shaders.resolve("gbuffers_terrain.fsh"),"#version 130\n/* DRAWBUFFERS:03 */\nuniform sampler2D gaux3,noisetex;void main(){gl_FragData[0]=texture2D(noisetex,vec2(0));gl_FragData[1]=texture2D(gaux3,vec2(0));}");
        Files.writeString(shaders.resolve("shaders.properties"),"texture.gbuffers_terrain.noisetex=tex/terrain.png\n");
        Files.write(shaders.resolve("tex/terrain.png"),new byte[]{1,2,3});
        var pack=new ShaderPackRepository(root).load("geometry");
        assertTrue(pack.targets().containsKey("colortex3"));assertTrue(pack.targets().containsKey("colortex6"));
        assertEquals("colortex6",pack.legacy().stageInputs().get("gbuffers_terrain").get("gaux3").source());
        assertEquals("texture:legacy_gbuffers_terrain_noisetex",pack.legacy().stageInputs().get("gbuffers_terrain").get("noisetex").source());
        assertFalse(pack.passes().isEmpty());assertTrue(pack.legacy().runtimeBlockers().isEmpty());
    }
}
