package org.enyo.lumen.client.pack;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LegacyShaderCompilerTest {
    @Test void overwriteMetadataTracksInitializedAttachmentsAndCoverageHazards()throws Exception{
        var safe=LegacyShaderCompiler.translate("composite.fsh","void main(){gl_FragData[0].rgb=vec3(1);gl_FragData[2]=vec4(1);}",LegacyShaderCompiler.Stage.FRAGMENT);
        // Without DRAWBUFFERS the targets are the written indices [0,2]; directives follow native locations.
        assertEquals(List.of(0,2),safe.drawBuffers());
        assertTrue(safe.source().contains("layout(location=1) out vec4 lumen_legacyOutput2;"));
        assertEquals("true",safe.directives().get("lumen.initializedOutput.0"));
        assertEquals("true",safe.directives().get("lumen.initializedOutput.1"));
        assertFalse(safe.directives().containsKey("lumen.initializedOutput.2"));
        for(String hazard:List.of("discard;","gl_SampleMask[0]=0;")){
            var unsafe=LegacyShaderCompiler.translate("composite.fsh","void main(){"+hazard+"gl_FragColor=vec4(1);}",LegacyShaderCompiler.Stage.FRAGMENT);
            assertFalse(unsafe.directives().containsKey("lumen.initializedOutput.0"));
        }
    }
    @Test void fullscreenProgramsDropDeclaredTargetsTheyNeverWrite()throws Exception{
        // Bliss nether/end composite: three targets declared, only indices 1 and 2 written.
        var partial=LegacyShaderCompiler.translate("world-1/composite3.fsh","/* RENDERTARGETS:3,14,12 */\nvoid main(){gl_FragData[1]=vec4(1);gl_FragData[2]=vec4(.5);}",LegacyShaderCompiler.Stage.FRAGMENT);
        assertEquals(List.of(14,12),partial.drawBuffers());
        assertTrue(partial.source().contains("layout(location=0) out vec4 lumen_legacyOutput1;"));
        assertTrue(partial.source().contains("layout(location=1) out vec4 lumen_legacyOutput2;"));
        assertEquals("true",partial.directives().get("lumen.initializedOutput.1"));
        // Fully written lists are unchanged.
        var full=LegacyShaderCompiler.translate("composite.fsh","/* RENDERTARGETS:3,14 */\nvoid main(){gl_FragData[0]=vec4(1);gl_FragData[1]=vec4(1);}",LegacyShaderCompiler.Stage.FRAGMENT);
        assertEquals(List.of(3,14),full.drawBuffers());
        // Geometry programs keep their declared targets; the geometry adapter fills gaps itself.
        var geometry=LegacyShaderCompiler.translate("gbuffers_terrain.fsh","/* RENDERTARGETS:3,14,12 */\nvoid main(){gl_FragData[1]=vec4(1);}",LegacyShaderCompiler.Stage.FRAGMENT);
        assertEquals(List.of(3,14,12),geometry.drawBuffers());
    }
    @Test void originalPostprocessingKeepsAuthoredMrtLocations()throws Exception{
        var authored=LegacyShaderCompiler.translate("deferred.fsh","#version 330\n/* RENDERTARGETS:0,5,6 */\nlayout(location=2) out vec4 Indirect;layout(location=0) out vec4 Color;layout(location=1) out vec4 Shadow;void main(){Indirect=vec4(.25);Shadow=vec4(.5);Color=vec4(1);}",LegacyShaderCompiler.Stage.FRAGMENT);
        String source=LegacyPostPrograms.bridge(authored,false,new LegacyExpressions(Map.of()),Map.of(),true);
        assertTrue(source.contains("#define LUMEN_NATIVE 1"));
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var fragment=compiler.createIntermediary("original MRT",source,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT)){
            com.mojang.blaze3d.vulkan.glsl.LumenOutputLocations.restore(fragment,source);
            for(var output:fragment.outputs())assertEquals(Integer.parseInt(output.name().substring("lumen_legacyOutput".length())),fragment.spirv().asIntBuffer().get(output.locationOffset()));
        }
    }
    @Test void inheritedStyleDefinitionsKeepTheirResolvedValues()throws Exception{
        String authored="#define QUALITY -1 // [-1 1 2]\n#if QUALITY == -1\n#undef QUALITY\n#define QUALITY 2\n#endif\nvoid main(){gl_FragColor=vec4(QUALITY);}";
        ShaderPackRepository.SourceReader reader=path->authored.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String source=new LegacyShaderCompiler.Expansion(reader,Map.of("QUALITY","-1")).expand("test.fsh");
        assertTrue(source.contains("#define QUALITY 2"));
        var program=LegacyShaderCompiler.translate("test.fsh",source,LegacyShaderCompiler.Stage.FRAGMENT);
        assertTrue(program.source().contains("vec4(2)"));compile("inherited style",program.source(),LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @Test void commentedNumericDefinitionsStayDisabled()throws Exception{
        ShaderPackRepository.SourceReader reader=path->"// #define QUALITY 2 // [1 2 3]\nfloat QUALITY=1;\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String source=new LegacyShaderCompiler.Expansion(reader,Map.of("QUALITY","3")).expand("test.fsh");
        assertTrue(source.contains("// #define QUALITY 2"));
        var program=LegacyShaderCompiler.translate("test.fsh",source+"void main(){gl_FragColor=vec4(QUALITY);}",LegacyShaderCompiler.Stage.FRAGMENT);
        compile("commented option",program.source(),LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @Test void continuedPropertiesExpandResourceAndExpressionMacros()throws Exception{
        String properties="#define WIDTH 64\ncustomTexture.lookup=lookup.bin TEXTURE_2D R8 WIDTH \\\n WIDTH RED UNSIGNED_BYTE\nuniform.float.value=WIDTH + \\\n 1\n";
        ShaderPackRepository.SourceReader reader=path->{if(!path.equals("shaders.properties"))throw new java.io.FileNotFoundException(path);return properties.getBytes(java.nio.charset.StandardCharsets.UTF_8);};
        var values=LegacyResources.properties(reader,Map.of(),"minecraft:overworld");
        assertEquals("lookup.bin TEXTURE_2D R8 64 64 RED UNSIGNED_BYTE",values.get("customTexture.lookup"));
        assertEquals(65,new LegacyExpressions(values).evaluate(name->0,0,true).get("value"));
    }
    @Test void fragmentMatricesAndFullscreenDefaultAttributesCompile()throws Exception{
        var fragment=LegacyShaderCompiler.translate("matrix.fsh","#version 130\nvoid main(){gl_FragColor=gl_ProjectionMatrix*vec4(1);}",LegacyShaderCompiler.Stage.FRAGMENT);
        compile("fragment matrix",LegacyPostPrograms.bridge(fragment,false,new LegacyExpressions(Map.of()),Map.of(),true),LegacyShaderCompiler.Stage.FRAGMENT);
        var vertex=LegacyShaderCompiler.translate("attributes.vsh","#version 130\nattribute vec4 mc_Entity;void main(){gl_Position=ftransform()+mc_Entity*0.0;}",LegacyShaderCompiler.Stage.VERTEX);
        compile("fullscreen attributes",LegacyPostPrograms.bridge(vertex,true,new LegacyExpressions(Map.of()),Map.of(),true),LegacyShaderCompiler.Stage.VERTEX);
        var linked=org.enyo.lumen.client.render.LegacyGeometryAdapter.pruneVaryings("#version 450\nvoid main(){gl_Position=vec4(1);}","#version 450\nin vec4 color;void main(){}");
        assertTrue(linked.startsWith("#version"));compile("missing fullscreen varying",linked,LegacyShaderCompiler.Stage.VERTEX);
    }
    @Test void decorativeCommentsAndReorderedImageQualifiersCompile()throws Exception{
        var p=LegacyShaderCompiler.translate("qualifiers.csh","#version 430\n//**//**// settings\nlayout(local_size_x=1) in;uniform layout(rg8) restrict writeonly image2D destination;void main(){imageStore(destination,ivec2(0),vec4(1));}",LegacyShaderCompiler.Stage.COMPUTE);
        assertEquals("image2D",p.samplers().get("destination"));compile("qualifiers",p.source(),LegacyShaderCompiler.Stage.COMPUTE);
    }
    @Test void irisPlayerCloudBiomeFogAndNormalUniformsAreBound()throws Exception{
        var p=LegacyShaderCompiler.translate("iris inputs.fsh","""
            #version 330 compatibility
            uniform vec3 playerLookVector;uniform vec3 playerBodyVector;uniform float cloudTime;uniform float rainfall;uniform float temperature;
            uniform int biome;uniform int biome_category;uniform int biome_precipitation;uniform int fogMode;uniform mat3 normalMatrix;
            #if IRIS_TAG_SUPPORT >= 2 && defined IRIS_HAS_TRANSLUCENCY_SORTING
            void main(){gl_FragColor=vec4(playerLookVector+playerBodyVector+normalMatrix*vec3(cloudTime+rainfall+temperature),float(biome+biome_category+biome_precipitation+fogMode));}
            #endif
            """,LegacyShaderCompiler.Stage.FRAGMENT);
        for(boolean fullscreen:new boolean[]{true,false}){
            String source=LegacyPostPrograms.bridge(p,false,new LegacyExpressions(Map.of()),Map.of(),fullscreen);
            for(String bound:List.of("vec3 playerLookVector=vec3(lumenLegacyExtras.playerLook.xyz)","float cloudTime=float(lumenLegacyExtras.playerLook.w)",
                "int biome_precipitation=int(int(lumenLegacyExtras.biomeInputs.z))","int fogMode=int(9729)","mat3 normalMatrix=mat3("))assertTrue(source.contains(bound),bound);
            assertFalse(source.contains("normalMatrix=mat3(0)"));
            compile("iris inputs "+fullscreen,source,LegacyShaderCompiler.Stage.FRAGMENT);
        }
    }
    @Test void unboundOptionalUniformUsesOpenGlZeroInitialization()throws Exception{
        var p=LegacyShaderCompiler.translate("optional.fsh","#version 130\nuniform float optionalPackInput;void main(){gl_FragColor=vec4(optionalPackInput);}",LegacyShaderCompiler.Stage.FRAGMENT);
        String source=LegacyPostPrograms.bridge(p,false,new LegacyExpressions(Map.of()),Map.of(),true);
        assertTrue(source.contains("float optionalPackInput=float(0)"));compile("optional",source,LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @Test void voxelFetchesAreBoundedInsideSamplerFunctions()throws Exception{
        var p=LegacyShaderCompiler.translate("bounded voxel.csh","""
            #version 430
            layout(local_size_x=1) in;
            uniform sampler3D flood;
            layout(rgba16f) uniform image3D outputImage;
            vec4 readLight(sampler3D image,ivec3 p){return texelFetch(image,p,0);}
            void main(){imageStore(outputImage,ivec3(0),readLight(flood,ivec3(0,64,0)));}
            """,LegacyShaderCompiler.Stage.COMPUTE);
        assertTrue(p.source().replaceAll("\\s+","").contains("lumen_legacyVolumeFetch(image,p,0)"));
        compile("bounded voxel",p.source(),LegacyShaderCompiler.Stage.COMPUTE);
    }
    @Test void sharedIncludesKeepOptionsAndDepthValidation()throws Exception{
        var files=new HashMap<String,String>();
        files.put("first.vsh","#include \"/shared.glsl\"\n#include \"/shared.glsl\"");
        files.put("second.fsh","#include \"/shared.glsl\"");
        files.put("shared.glsl","#define QUALITY 1 // [1 2 3]\nconst float strength=1.0; // [1.0 2.0]");
        var reads=new HashMap<String,Integer>();
        ShaderPackRepository.SourceReader reader=path->{reads.merge(path,1,Integer::sum);return files.get(path).getBytes(java.nio.charset.StandardCharsets.UTF_8);};
        var expansion=new LegacyShaderCompiler.Expansion(reader,Map.of("QUALITY","2","strength","2.0"));
        assertEquals(LegacyShaderCompiler.expand(reader,"first.vsh",Map.of("QUALITY","2","strength","2.0"),new ArrayDeque<>()),expansion.expand("first.vsh"));
        reads.clear();expansion=new LegacyShaderCompiler.Expansion(reader,Map.of());
        expansion.expand("first.vsh");expansion.expand("second.fsh");assertEquals(1,reads.get("shared.glsl"));
        for(int i=0;i<32;i++)files.put("chain"+i,"#include \"/"+(i==31?"shared.glsl":"chain"+(i+1))+"\"");
        var cached=expansion;assertThrows(java.io.IOException.class,()->cached.expand("chain0"));
        files.put("cycle","#include \"/cycle\"");assertThrows(java.io.IOException.class,()->cached.expand("cycle"));
        assertTrue(new LegacyShaderCompiler.Expansion(reader,Map.of("QUALITY","3")).expand("second.fsh").contains("#define QUALITY 3"));
    }
    @Test void implicitIrisLineInputsAndMatricesAreDeclared()throws Exception{
        var vertex=LegacyShaderCompiler.translate("implicit line.vsh","#version 330\nvoid main(){gl_Position=projectionMatrix*modelViewMatrix*vec4(vaPosition+vaNormal,1);}",LegacyShaderCompiler.Stage.VERTEX);
        assertEquals("mat4",vertex.uniforms().get("projectionMatrix"));assertEquals("mat4",vertex.uniforms().get("modelViewMatrix"));
        assertTrue(vertex.source().contains("in vec3 vaPosition;"));assertTrue(vertex.source().contains("in vec3 vaNormal;"));
        compile("implicit line",vertex.source(),LegacyShaderCompiler.Stage.VERTEX);
    }
    @Test void matrixAndCustomUniformBindingsPreserveFunctionParameterScopes()throws Exception{
        var fragment=LegacyShaderCompiler.translate("scoped.fsh","""
            #version 330
            uniform mat4 gbufferProjection;
            uniform float gain;
            float scoped(mat4 gbufferProjection,float gain){gbufferProjection[0][0]=gain;return gbufferProjection[0][0];}
            void main(){gl_FragColor=vec4(scoped(gbufferProjection,gain));}
            """,LegacyShaderCompiler.Stage.FRAGMENT);
        String source=LegacyPostPrograms.bridge(fragment,false,new LegacyExpressions(Map.of("uniform.float.gain","1")),Map.of(),true);
        compile("scoped uniforms",source,LegacyShaderCompiler.Stage.FRAGMENT);
        assertFalse(source.contains("#define gbufferProjection"));
    }
    @Test void modernFullscreenInputsAreGeneratedAndGeometryVaryingsAvoidNativeAttributes()throws Exception{
        var vertex=LegacyShaderCompiler.translate("modern.vsh","#version 330\nin vec3 vaPosition;in vec2 vaUV0;out vec2 uv;void main(){uv=vaUV0;gl_Position=vec4(vaPosition.xy*2-1,0,1);}",LegacyShaderCompiler.Stage.VERTEX);
        String fullscreen=LegacyPostPrograms.bridge(vertex,true,new LegacyExpressions(Map.of()),Map.of(),true);
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("modern fullscreen",fullscreen,com.mojang.blaze3d.shaders.ShaderType.VERTEX)){
            assertTrue(compiled.inputs().isEmpty());
        }
        var geometry=LegacyShaderCompiler.translate("normal.vsh","#version 330\nout vec3 Normal;void main(){Normal=gl_Normal;gl_Position=ftransform();}",LegacyShaderCompiler.Stage.VERTEX);
        assertTrue(geometry.varyings().containsKey("lumen_legacyVaryingNormal"));
        compile("normal varying",geometry.source(),LegacyShaderCompiler.Stage.VERTEX);
    }
    @Test void legacyMathDefinitionsAndVectorInitializersCompile()throws Exception{
        var p=LegacyShaderCompiler.translate("legacyMath","#version 130\nuniform vec4 tint=vec4(0.1,0.2,0.3,1);float fma(float a,float b,float c){return a*b+c;}float tanh(float x){return (exp(x)-exp(-x))/(exp(x)+exp(-x));}void main(){gl_FragColor=tint*fma(1.0,2.0,tanh(0.0));}",LegacyShaderCompiler.Stage.FRAGMENT);
        assertEquals("vec4(0.1,0.2,0.3,1)",p.directives().get("uniformDefault.tint").replaceAll("\\s+",""));assertEquals(Map.of("tint","vec4"),p.uniforms());
        compile("legacyMath",p.source(),LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @Test void extendedTargetsAndUniformDefaultsArePreserved()throws Exception{
        var p=LegacyShaderCompiler.translate("extended","#version 330\n/* RENDERTARGETS: 0, 12, 15 */\nuniform float armor = 0.0;void main(){gl_FragData[0]=vec4(armor);gl_FragData[1]=vec4(1);gl_FragData[2]=vec4(1);}",LegacyShaderCompiler.Stage.FRAGMENT);
        assertEquals(List.of(0,12,15),p.drawBuffers());assertEquals("float",p.uniforms().get("armor"));assertEquals("0.0",p.directives().get("uniformDefault.armor"));
        compile("extended",p.source(),LegacyShaderCompiler.Stage.FRAGMENT);
        var bridged=LegacyPostPrograms.bridge(p,false,new LegacyExpressions(Map.of()),Map.of(),true);
        assertTrue(bridged.contains("float armor=0.0;"));
    }
    @Test void typedModernOutputsPreserveAuthoredTypesAndLogicalLocations()throws Exception{
        var p=LegacyShaderCompiler.translate("sky","#version 330\n/* RENDERTARGETS:0,3,6 */\nlayout(location=0) out vec3 rgb;layout(location=1) out vec2 rg;layout(location=2) out float red;void main(){rgb=vec3(0.5);rg=rgb.xy;red=rg.x;}",LegacyShaderCompiler.Stage.FRAGMENT);
        assertEquals(List.of(0,3,6),p.drawBuffers());assertTrue(p.source().contains("vec3 rgb;"));assertTrue(p.source().contains("lumen_legacyOutput0=vec4(rgb,1)"));
        compile("sky",p.source(),LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @Test void uniformUsageMatchesWholeIdentifiers()throws Exception{
        var unused=LegacyShaderCompiler.translate("unused","#version 130\nuniform float unsupported;void main(){float unsupportedSuffix=1.0;gl_FragColor=vec4(unsupportedSuffix);}",LegacyShaderCompiler.Stage.FRAGMENT);
        var source=LegacyPostPrograms.bridge(unused,false,new LegacyExpressions(Map.of()),Map.of(),true);
        assertFalse(source.contains("float unsupported="));
        compile("unused",source,LegacyShaderCompiler.Stage.FRAGMENT);
        var used=LegacyShaderCompiler.translate("used","#version 130\nuniform float unsupported;void main(){gl_FragColor=vec4(unsupported);}",LegacyShaderCompiler.Stage.FRAGMENT);
        var usedSource=LegacyPostPrograms.bridge(used,false,new LegacyExpressions(Map.of()),Map.of(),true);
        assertTrue(usedSource.contains("float unsupported=float(0)"));
        compile("used",usedSource,LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @Test void compatibilityFragmentColorUsesAuthoredVarying()throws Exception{
        var p=LegacyShaderCompiler.translate("lightning","#version 130\nvarying vec4 glColor;void main(){gl_FragColor=vec4(glColor.rgb,gl_Color.a);}",LegacyShaderCompiler.Stage.FRAGMENT);
        assertFalse(p.source().contains("gl_Color"));assertTrue(p.source().contains("glColor.a"));
        compile("lightning",p.source(),LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @Test void activeOutputsAndLegacySyntaxAreTranslated()throws Exception{
        String source="#version 130\n#define A 1\n#if A\n/* DRAWBUFFERS:0367 */\n#else\n/* DRAWBUFFERS:0 */\n#endif\nuniform float wetness; varying vec2 uv;void main(){gl_FragData[0]=vec4(uv,wetness,1);gl_FragData[1]=vec4(1);}";
        var p=LegacyShaderCompiler.translate("test",source,LegacyShaderCompiler.Stage.FRAGMENT);
        assertEquals(List.of(0,3,6,7),p.drawBuffers());assertEquals("float",p.uniforms().get("wetness"));
        assertFalse(p.source().contains("gl_FragData"));assertTrue(p.source().contains("in vec2 uv"));
    }
    @Test void originalSolasProgramsCompileToSpirv()throws Exception{
        Path root=Path.of(System.getProperty("user.home"),"Downloads","Solas Shader V3.7b","shaders");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(root));
        ShaderPackRepository.SourceReader reader=path->Files.readAllBytes(root.resolve(path));
        var errors=new ArrayList<String>();int count=0;
        try(var files=Files.walk(root)){
            for(Path file:files.filter(p->p.toString().matches(".*\\.(vsh|fsh|csh)$")).sorted().toList()){
                String name=root.relativize(file).toString().replace((char)92,'/');
                String base=file.getFileName().toString();if(base.startsWith("dh_")||base.startsWith("voxy")||base.startsWith("clrwl"))continue;
                var stage=name.endsWith("vsh")?LegacyShaderCompiler.Stage.VERTEX:name.endsWith("fsh")?LegacyShaderCompiler.Stage.FRAGMENT:LegacyShaderCompiler.Stage.COMPUTE;
                try{
                    var p=LegacyShaderCompiler.load(reader,name,stage,Map.of());
                    Path output=Path.of(".work/legacy-translated").resolve(name);Files.createDirectories(output.getParent());Files.writeString(output,p.source());
                    compile(name,p.source(),stage);count++;
                }catch(Exception e){errors.add(name+": "+e.getMessage());}
            }
        }
        assertTrue(errors.isEmpty(),String.join("\n",errors));assertTrue(count>=100);System.out.println("Original Solas programs compiled: "+count);
    }
    static long compileNative(long compiler,String source,int kind,String name,long options){
        var a=org.lwjgl.system.MemoryUtil.memUTF8(source,false);var b=org.lwjgl.system.MemoryUtil.memUTF8(name);var c=org.lwjgl.system.MemoryUtil.memUTF8("main");
        try{return org.lwjgl.util.shaderc.Shaderc.shaderc_compile_into_spv(compiler,a,kind,b,c,options);}finally{org.lwjgl.system.MemoryUtil.memFree(a);org.lwjgl.system.MemoryUtil.memFree(b);org.lwjgl.system.MemoryUtil.memFree(c);}
    }
    @org.junit.jupiter.api.Test void conservativeDepthAndSubgroupVotesKeepTheirNativeMeaning()throws Exception{
        var program=LegacyShaderCompiler.translate("vote.fsh","#version 460\nlayout(depth_unchanged) out float gl_FragDepth;layout(location=0) out vec4 color;void main(){if(allInvocationsARB(false))discard;color=vec4(max3(0.1,0.2,0.3));}",LegacyShaderCompiler.Stage.FRAGMENT);
        org.junit.jupiter.api.Assertions.assertTrue(program.source().contains("out float gl_FragDepth"));
        org.junit.jupiter.api.Assertions.assertFalse(program.source().contains("vec4(gl_FragDepth"));
        compile("vote.fsh",program.source(),LegacyShaderCompiler.Stage.FRAGMENT);
    }
    @org.junit.jupiter.api.Test void integerOutputsRetainPackedBitsAndSharedDeclarations()throws Exception{
        var fragment=LegacyShaderCompiler.translate("integer.fsh","#version 450\nconst float marker=1;const float marker=1;layout(location=0) out uvec4 packed;void main(){packed=uvec4(0xffffffffu);}",LegacyShaderCompiler.Stage.FRAGMENT);
        org.junit.jupiter.api.Assertions.assertTrue(fragment.source().contains("out uvec4 lumen_legacyOutput0"));
        compile("integer.fsh",fragment.source(),LegacyShaderCompiler.Stage.FRAGMENT);
        var vertex=LegacyShaderCompiler.translate("modern.vsh","#version 450\nin vec3 vaNormal,vaPosition;void main(){gl_Position=vec4(vaPosition+vaNormal,1);}",LegacyShaderCompiler.Stage.VERTEX);
        compile("modern.vsh",vertex.source(),LegacyShaderCompiler.Stage.VERTEX);
    }
    @org.junit.jupiter.api.Test void largeComputeSourceDoesNotUseTheNativeThreadStack(){
        var binary=org.enyo.lumen.client.render.ComputeCompiler.compile("large.csh","#version 450\n/*"+"x".repeat(128*1024)+"*/\nlayout(local_size_x=1) in;void main(){}");
        try{org.junit.jupiter.api.Assertions.assertTrue(binary.remaining()>20);}finally{org.lwjgl.system.MemoryUtil.memFree(binary);}
    }
    static void compile(String name,String source,LegacyShaderCompiler.Stage stage){
        long compiler=org.lwjgl.util.shaderc.Shaderc.shaderc_compiler_initialize(),options=org.lwjgl.util.shaderc.Shaderc.shaderc_compile_options_initialize(),result=0;
        try{
            var s=org.lwjgl.util.shaderc.Shaderc.class;
            org.lwjgl.util.shaderc.Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options,true);
            org.lwjgl.util.shaderc.Shaderc.shaderc_compile_options_set_target_env(options,org.lwjgl.util.shaderc.Shaderc.shaderc_target_env_vulkan,org.lwjgl.util.shaderc.Shaderc.shaderc_env_version_vulkan_1_2);
            org.lwjgl.util.shaderc.Shaderc.shaderc_compile_options_set_auto_map_locations(options,true);
            int kind=stage.shadercKind;
            result=compileNative(compiler,source,kind,name,options);
            if(org.lwjgl.util.shaderc.Shaderc.shaderc_result_get_compilation_status(result)!=0)throw new IllegalArgumentException(org.lwjgl.util.shaderc.Shaderc.shaderc_result_get_error_message(result));
        }finally{if(result!=0)org.lwjgl.util.shaderc.Shaderc.shaderc_result_release(result);org.lwjgl.util.shaderc.Shaderc.shaderc_compile_options_release(options);org.lwjgl.util.shaderc.Shaderc.shaderc_compiler_release(compiler);}
    }
}



