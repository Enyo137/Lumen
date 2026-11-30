package org.enyo.lumen.client.render;

import java.util.Map;
import java.util.List;
import org.enyo.lumen.client.pack.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegacyGeometryAdapterTest {
    @Test void modernLightingAlphaDoesNotReceiveLegacyTransparencyDiscard(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root)throws Exception{
        for(boolean modern:new boolean[]{false,true}){
            var shaders=root.resolve("pack-"+modern+"/shaders");java.nio.file.Files.createDirectories(shaders);
            String vertex="#version 330\nvoid main(){gl_Position=ftransform();}";
            String fragment=modern?"#version 330\nlayout(location=0) out vec4 color;void main(){color=vec4(1,1,1,0);}":"#version 130\nvoid main(){gl_FragColor=vec4(1,1,1,0);}";
            for(String program:java.util.List.of("final","gbuffers_terrain")){
                java.nio.file.Files.writeString(shaders.resolve(program+".vsh"),vertex);java.nio.file.Files.writeString(shaders.resolve(program+".fsh"),fragment);
            }
            var pack=new ShaderPackRepository(root).load("pack-"+modern);
            var draw=new LegacyDraw(pack,"gbuffers_terrain",pack.terrain().outputs(),false,false,-1,8);
            String source=draw.fragmentSource();assertEquals(!modern,source.contains("if(!(lumen_legacyOutput0.a>0.1))discard;"));
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("lighting alpha",source,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT)){assertNotNull(compiled);}
        }
    }
    @Test void textureFreeTextProgramDoesNotGainAnUnboundFontSampler(){
        String source="#version 450\nlayout(location=0) out vec4 color;void main(){color=vec4(0);}";
        assertEquals(source,LegacyFontShader.decorate(source));
    }
    @Test void localColorCanShadowAGlobalSamplerInItsInitializer()throws Exception{
        String source="#version 450\nuniform sampler2D texture;layout(location=0) out vec4 color;void main(){vec4 texture=texture(texture,vec2(0));color=texture;}";
        source=LegacyDraw.isolateSamplerLocals(source,java.util.Set.of("texture"));
        assertTrue(source.contains("vec4 lumen_originalLocal_texture_0=texture(texture,"));
        assertTrue(source.contains("color=lumen_originalLocal_texture_0;"));
        source=source.replaceAll("\\btexture\\b(?!\\s*\\()","Source");
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("shadowed sampler",source,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT)){assertNotNull(compiled);}
    }
    @Test void samplerAliasesPreserveStructFields(){
        String source="struct Material {vec2 lightmap;};uniform sampler2D lightmap;void main(){Material material;material.lightmap=vec2(1);}";
        assertEquals(source,LegacyDraw.isolateSamplerLocals(source,java.util.Set.of("lightmap")));
    }
    @Test void missingVaryingsReceiveIrisDefaultsWithoutTreatingParametersAsInputs()throws Exception{
        var v=LegacyShaderCompiler.translate("repair.vsh","#version 130\nvoid main(){gl_Position=ftransform();}",LegacyShaderCompiler.Stage.VERTEX);
        var f=LegacyShaderCompiler.translate("repair.fsh","#version 130\nflat varying float Flashing;float helper(in float parameter);float helper(in float parameter){return parameter;}void main(){gl_FragColor=vec4(helper(Flashing));}",LegacyShaderCompiler.Stage.FRAGMENT);
        String source=LegacyGeometryAdapter.terrainVertex(NATIVE,v,f,com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,false,false,new LegacyExpressions(Map.of()),Map.of(),null);
        assertTrue(source.contains("flat out float Flashing;"));assertTrue(source.contains("Flashing=float(0)"));assertFalse(source.contains("out float parameter"));
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("varying repair",source,com.mojang.blaze3d.shaders.ShaderType.VERTEX)){assertNotNull(compiled);}
    }
    @Test void installedBlissWaterAndEmissiveDrawRulesCompile()throws Exception{
        String directory=System.getProperty("lumen.packAuditDirectory");
        org.junit.jupiter.api.Assumptions.assumeTrue(directory!=null&&!directory.isBlank());
        var folder=java.nio.file.Path.of(directory);
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isRegularFile(folder.resolve("Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip")));
        var pack=new ShaderPackRepository(folder).load("Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip");
        for(boolean water:new boolean[]{false,true}){
            String name=water?LegacyDrawPrograms.select(pack.legacy(),"gbuffers_water"):LegacyDrawPrograms.geometry(pack.legacy(),GeometryStage.ENTITY_GLOWING);
            var outputs=water?pack.terrain().outputs():pack.geometry().get(GeometryStage.ENTITY_GLOWING.key).outputs();
            var draw=new LegacyDraw(pack,name,outputs,false,false,-1,water?17:11);
            String source=LegacyDraw.isolateNativeDefines(draw.fragmentSource(),java.util.Set.of("EMISSIVE"),false).replace("#version 450","#version 450\n#define EMISSIVE");
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("Bliss draw rules",source,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT)){assertNotNull(compiled);}
        }
    }
    @Test void nativeShaderFlagCannotEraseAuthoredVarying()throws Exception{
        var vertex=LegacyShaderCompiler.translate("entity.vsh","#version 130\nvarying float EMISSIVE;void main(){EMISSIVE=gl_Color.a;gl_Position=ftransform();}",LegacyShaderCompiler.Stage.VERTEX);
        var fragment=LegacyShaderCompiler.translate("entity.fsh","#version 130\nvarying float EMISSIVE;void main(){gl_FragColor=vec4(EMISSIVE);}",LegacyShaderCompiler.Stage.FRAGMENT);
        String nativeSource=NATIVE.replace("void main(){","void main(){\n#ifdef EMISSIVE\nvertexColor=vec4(1);\n#endif\n");
        String v=LegacyGeometryAdapter.terrainVertex(nativeSource,vertex,fragment,com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,false,false,new LegacyExpressions(Map.of()),Map.of(),null);
        String f=LegacyGeometryAdapter.fragment(fragment,new LegacyExpressions(Map.of()),Map.of(),java.util.List.of(0),false);
        for(var entry:Map.of(com.mojang.blaze3d.shaders.ShaderType.VERTEX,v,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT,f).entrySet()){
            boolean isVertex=entry.getKey()==com.mojang.blaze3d.shaders.ShaderType.VERTEX;
            String isolated=LegacyDraw.isolateNativeDefines(entry.getValue(),java.util.Set.of("EMISSIVE"),isVertex).replace("#version 450","#version 450\n#define EMISSIVE");
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("isolated flags",isolated,entry.getKey())){assertNotNull(compiled);}
        }
    }
    @Test void inactiveOutputsAndProgramsWithoutPresentationColorCompile()throws Exception{
        var fragment=LegacyShaderCompiler.translate("geometry.fsh","""
            #version 330
            /* DRAWBUFFERS:3 */
            layout(location=0) out vec4 activeColor;
            layout(location=1) out vec4 ignoredColor;
            void main(){activeColor=vec4(0.5);ignoredColor=vec4(1);}
            """,LegacyShaderCompiler.Stage.FRAGMENT);
        String source=LegacyGeometryAdapter.fragment(fragment,new LegacyExpressions(Map.of()),Map.of(),java.util.List.of(3),false);
        assertTrue(source.contains("vec4 lumen_legacyOutput1;"));
        assertTrue(source.contains("lumen_legacySceneColor=vec4(0)"));
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("inactive outputs",source,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT)){
            assertEquals(2,compiled.outputs().size());
        }
    }
    @Test void originalPerspectiveViewSplitKeepsWorldPositionsStableUnderBobbingAndPortalDistortion(){
        var context=FrameContext.empty();context.baseProjection().setPerspective(1.1f,1.7f,0.05f,512);
        var effect=new org.joml.Matrix4f().translate(0.02f,0.04f,0).rotateZ(0.035f).scale(1,0.98f,1);
        context.projection().set(context.baseProjection()).mul(effect);context.view().rotationYXZ(0.4f,-0.2f,0);
        var world=new org.joml.Vector4f(5,3,-20,1);
        var nativeClip=new org.joml.Matrix4f(context.projection()).mul(context.view()).transform(new org.joml.Vector4f(world));
        var legacyClip=new org.joml.Matrix4f(context.baseProjection()).mul(context.legacyView()).transform(new org.joml.Vector4f(world));
        assertTrue(nativeClip.equals(legacyClip,0.0001f));
        var reconstructed=new org.joml.Matrix4f(context.baseProjection()).mul(context.legacyView()).invert().transform(legacyClip);
        reconstructed.div(reconstructed.w);assertTrue(world.equals(reconstructed,0.001f),"Reconstructed world position: "+reconstructed);
    }
    @Test void voxelOriginChangesAtSectionBoundariesInsteadOfEveryPlayerStep(){
        assertEquals(0,BlockVolume.alignedOrigin(0.25));assertEquals(0,BlockVolume.alignedOrigin(15.99));
        assertEquals(16,BlockVolume.alignedOrigin(16));assertEquals(-16,BlockVolume.alignedOrigin(-0.01));
        assertEquals(-32,BlockVolume.alignedOrigin(-16.01));
    }
    private static final String NATIVE="""
        #version 330
        layout(std140) uniform NativeTerrain {mat4 ProjMat;mat4 ModelViewMat;ivec3 ChunkPosition;ivec3 CameraBlockPos;vec3 CameraOffset;};
        in vec3 Position;in vec4 Color;in vec2 UV0;in ivec2 UV2;
        out vec4 vertexColor;
        void main(){vertexColor=Color;gl_Position=ProjMat*ModelViewMat*vec4(Position+vec3(ChunkPosition-CameraBlockPos)+CameraOffset,1);}
        """;
    /** Shaped like 26.2's rendertype_clouds.vsh: a vertices[] array and no vertex(int) helper (26.3 has the reverse). */
    private static final String NATIVE_CLOUDS_262="""
        #version 330
        layout(std140) uniform DynamicTransforms {mat4 ModelViewMat;vec4 ColorModulator;vec3 ModelOffset;mat4 TextureMat;};
        layout(std140) uniform Projection {mat4 ProjMat;};
        layout(std140) uniform CloudInfo {vec4 CloudColor;vec3 CloudOffset;vec3 CellSize;};
        uniform isamplerBuffer CloudFaces;
        out vec4 vertexColor;
        const vec3[] vertices=vec3[](vec3(1,0,0),vec3(1,0,1),vec3(0,0,1),vec3(0,0,0));
        void main(){
            int index=(gl_VertexID/4)*3;int cellX=texelFetch(CloudFaces,index).r;
            vec3 pos=vertices[gl_VertexID%4]*CellSize+vec3(cellX,0,0)*CellSize+CloudOffset;
            gl_Position=ProjMat*ModelViewMat*vec4(pos,1.0);vertexColor=CloudColor;
        }
        """;
    @Test void originalCloudProgramsCompileAgainstTheMinecraft262CloudShader()throws Exception{
        var f=LegacyShaderCompiler.translate("gbuffers_clouds.fsh","#version 130\nvarying vec4 color;void main(){gl_FragData[0]=color;}",LegacyShaderCompiler.Stage.FRAGMENT);
        // Solas-like: plain ftransform, then one using quad attributes (lumen_quadAttributes / lumen_cloudVertex).
        for(String body:List.of("color=gl_Color;gl_Position=ftransform();","color=gl_Color+vec4(at_midBlock.xyz,0)+mc_midTexCoord;gl_Position=ftransform();")){
            var v=LegacyShaderCompiler.translate("gbuffers_clouds.vsh","#version 130\nattribute vec4 at_midBlock;attribute vec4 mc_midTexCoord;varying vec4 color;void main(){"+body+"}",LegacyShaderCompiler.Stage.VERTEX);
            String adapted=LegacyGeometryAdapter.geometryVertex(NATIVE_CLOUDS_262,v,f,com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION,false,false,-1,new LegacyExpressions(Map.of()),Map.of());
            assertFalse(adapted.matches("(?s).*[^_A-Za-z]vertex\\(.*"),"must not depend on 26.3's vertex(int) helper");
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("clouds",adapted,com.mojang.blaze3d.shaders.ShaderType.VERTEX)){
                assertFalse(compiled.outputs().isEmpty());
            }
        }
    }
    @Test void originalVertexWavingAndShadowDistortionCompileWithRealQuadAttributes()throws Exception{
        var v=LegacyShaderCompiler.translate("terrain.vsh","""
            #version 130
            attribute vec4 mc_Entity;attribute vec4 at_tangent;attribute vec4 mc_midTexCoord;attribute vec4 at_midBlock;
            varying vec2 uv,unused;varying vec4 info;
            void main(){uv=gl_MultiTexCoord0.xy;unused=mc_midTexCoord.xy;info=vec4(at_tangent.x,gl_Normal.z,mc_Entity.x,at_midBlock.y);
                gl_Position=ftransform();gl_Position.x+=sin(gl_Vertex.y)*0.01;gl_Position.xy/=1.0+length(gl_Position.xy)*0.1;}
            """,LegacyShaderCompiler.Stage.VERTEX);
        var f=LegacyShaderCompiler.translate("terrain.fsh","#version 130\nvarying vec2 uv;varying vec4 info;void main(){gl_FragColor=info+vec4(uv,0,0);}",LegacyShaderCompiler.Stage.FRAGMENT);
        for(boolean shadow:new boolean[]{false,true}){
            String result=LegacyGeometryAdapter.terrainVertex(NATIVE,v,f,com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,false,shadow,new LegacyExpressions(Map.of()),Map.of("shadowModelView","mat4(1)","shadowProjection","mat4(1)"),"int lumen_originalMaterial(vec3 p){return 7;}");
            assertTrue(result.contains("sin(lumen_legacyVertex.y)"));assertTrue(result.contains("lumen_quadAttributes()"));assertFalse(result.contains("out vec2 unused;"));
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("legacy mesh",result,com.mojang.blaze3d.shaders.ShaderType.VERTEX)){
                assertEquals(2,compiled.outputs().size());
            }
        }
        assertThrows(java.io.IOException.class,()->LegacyGeometryAdapter.terrainVertex(NATIVE,v,f,com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,false,false,new LegacyExpressions(Map.of()),Map.of(),null));
    }
    @Test void unchangedSolasTerrainAndVoxelShadowCompileThroughTheNativeMeshAdapter()throws Exception{
        var root=java.nio.file.Path.of(System.getProperty("user.home"),"Downloads","Solas Shader V3.7b");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isDirectory(root));
        var pack=new ShaderPackRepository(root.getParent()).load(root.getFileName().toString());
        var expressions=new LegacyExpressions(pack.legacy().properties());
        for(String name:new String[]{"gbuffers_terrain","shadow"}){
            var vertex=pack.legacy().programs().get(name+".vsh");var fragment=pack.legacy().programs().get(name+".fsh");
            String adapted=LegacyGeometryAdapter.terrainVertex(NATIVE,vertex,fragment,com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,false,name.equals("shadow"),expressions,
                    Map.of("renderStage","1"),LegacyMaterialVolume.GLSL);
            adapted=StorageShader.decorate(adapted,pack,null);
            assertTrue(adapted.contains("lumen_sourceState!=0u?lumen_originalStateMaterial(lumen_sourceState)"));
            assertTrue(adapted.contains("lumen_originalStateMaterial(lumen_sourceState):-1)"));
            assertFalse(adapted.contains(":lumen_originalMaterial(lumen_originalCenter)"));
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary(name,adapted,com.mojang.blaze3d.shaders.ShaderType.VERTEX)){
                assertFalse(compiled.outputs().isEmpty());
            }
            if(name.equals("shadow")){assertTrue(adapted.contains("imageStore"));assertTrue(adapted.contains("LumenImage_voxel_img"));}
        }
    }
    @Test void irisCelestialCycleMatchesSunriseNoonSunsetAndMidnight(){
        assertEquals(0.25f,LegacyFrameInputs.celestialCycle(0),0.00001f);
        assertEquals(0.5f,LegacyFrameInputs.celestialCycle((float)(Math.PI/2)),0.00001f);
        assertEquals(0.75f,LegacyFrameInputs.celestialCycle((float)Math.PI),0.00001f);
        float sunrise=LegacyFrameInputs.celestialCycle((float)(-Math.PI/2));
        assertTrue(sunrise<0.00001f||sunrise>0.99999f);
    }
    @Test void skyPassRenderStagesMatchIrisPhases(){
        assertEquals(1,LegacyDrawPrograms.skyRenderStage("Sky disc"));
        assertEquals(2,LegacyDrawPrograms.skyRenderStage("Sunrise sunset"));
        assertEquals(3,LegacyDrawPrograms.skyRenderStage("End flash"));
        assertEquals(4,LegacyDrawPrograms.skyRenderStage("Sky sun"));
        assertEquals(5,LegacyDrawPrograms.skyRenderStage("Sky moon"));
        assertEquals(6,LegacyDrawPrograms.skyRenderStage("Stars"));
        assertEquals(7,LegacyDrawPrograms.skyRenderStage("Sky dark"));
        assertEquals(1,LegacyDrawPrograms.skyRenderStage("End sky"));
        assertEquals(-1,LegacyDrawPrograms.skyRenderStage("Clouds"));
        assertEquals(1,LegacyDrawPrograms.renderStage(GeometryStage.SKY_BASIC));
        assertEquals(3,LegacyDrawPrograms.renderStage(GeometryStage.SKY_TEXTURED));
    }
    @Test void positionOnlyCastersHaveFiniteFallbackTangents()throws Exception{
        String mesh=LegacyMeshAttributes.source(com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR,false);
        assertTrue(mesh.contains("return vec2(0);"));
        String source="#version 450\n"+mesh+"\nvoid main(){LumenQuadAttributes q=lumen_quadAttributes();gl_Position=vec4(q.center+q.normal+q.tangent.xyz,1);}";
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("position caster",source,com.mojang.blaze3d.shaders.ShaderType.VERTEX)){
            assertNotNull(compiled);
        }
    }
    @Test void sodiumCompressedQuadDecoderCompiles()throws Exception{
        var format=com.mojang.blaze3d.vertex.VertexFormat.builder(0)
            .addAttribute("a_Position",com.mojang.blaze3d.GpuFormat.RG32_UINT)
            .addAttribute("a_Color",com.mojang.blaze3d.GpuFormat.RGBA8_UNORM)
            .addAttribute("a_TexCoord",com.mojang.blaze3d.GpuFormat.RG16_UINT)
            .addAttribute("a_LightAndData",com.mojang.blaze3d.GpuFormat.RGBA8_UINT).build();
        String mesh=LegacyMeshAttributes.source(format,true);
        String source="#version 450\nlayout(push_constant) uniform NativePush {float u_TexCoordShrink;layout(offset=64) uint lumenVertexBase;layout(offset=68) uint lumenQuadOrigin;};\n"+mesh+
            "\nvoid main(){LumenQuadAttributes q=lumen_quadAttributes();gl_Position=vec4(q.center+q.normal+q.tangent.xyz,1);}";
        try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiled=compiler.createIntermediary("Sodium caster",LegacyMeshAttributes.drawParameters(source),com.mojang.blaze3d.shaders.ShaderType.VERTEX)){
            assertNotNull(compiled);
        }
    }
    @Test void authoredWorldFragmentDepthIsConvertedAndConservativeDirectionReversed()throws Exception{
        var fragment=LegacyShaderCompiler.translate("depth.fsh","#version 330\nlayout(depth_greater) out float gl_FragDepth;void main(){gl_FragColor=vec4(1);gl_FragDepth=0.75;}",LegacyShaderCompiler.Stage.FRAGMENT);
        for(boolean shadow:new boolean[]{false,true}){
            String source=LegacyGeometryAdapter.fragment(fragment,new LegacyExpressions(Map.of()),Map.of(),List.of(0),shadow);
            assertEquals(!shadow,source.contains("gl_FragDepth=1.0-clamp(gl_FragDepth,0.0,1.0);"));
            assertTrue(source.contains(shadow?"layout(depth_greater)":"layout(depth_less)"));
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var module=compiler.createIntermediary("authored depth",source,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT)){assertNotNull(module);}
        }
        var readonly=LegacyShaderCompiler.translate("readonly.fsh","#version 330\nlayout(depth_unchanged) out float gl_FragDepth;void main(){gl_FragColor=vec4(1);}",LegacyShaderCompiler.Stage.FRAGMENT);
        String source=LegacyGeometryAdapter.fragment(readonly,new LegacyExpressions(Map.of()),Map.of(),List.of(0),false);
        assertFalse(source.contains("gl_FragDepth="));
    }
    @Test void entityPoseNormalsMaterialIdsAndLogicalMrtLocationsArePreserved()throws Exception{
        String nativeEntity="""
            #version 450
            layout(std140) uniform NativeEntity {mat4 ProjMat;mat4 ModelViewMat;};
            in vec3 Position;in vec4 Color;in vec2 UV0;in ivec2 UV2;in vec3 Normal;
            out vec2 texCoord0;out vec4 vertexColor;
            void main(){texCoord0=UV0;vertexColor=Color;gl_Position=ProjMat*ModelViewMat*vec4(Position,1);}
            """;
        var vertex=LegacyShaderCompiler.translate("entity.vsh","""
            #version 130
            in vec4 mc_Entity;layout(location=7) in vec4 at_tangent;in vec4 at_midBlock;in vec3 mc_midTexCoord;
            varying vec3 normal;varying vec2 uv;varying float id;
            void main(){normal=gl_NormalMatrix*gl_Normal;uv=gl_MultiTexCoord0.xy;id=mc_Entity.x+at_tangent.w+at_midBlock.w+mc_midTexCoord.z;gl_Position=ftransform();}
            """,LegacyShaderCompiler.Stage.VERTEX);
        var fragment=LegacyShaderCompiler.translate("entity.fsh","""
            #version 130
            /* DRAWBUFFERS:036 */
            varying vec3 normal;varying vec2 uv;varying float id;
            void main(){gl_FragData[0]=vec4(uv,id,gl_FragCoord.z);gl_FragData[1]=vec4(normal,1);gl_FragData[2]=vec4(0.5);}
            """,LegacyShaderCompiler.Stage.FRAGMENT);
        for(boolean shadow:new boolean[]{false,true}){
            String v=LegacyGeometryAdapter.geometryVertex(nativeEntity,vertex,fragment,com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY,false,shadow,10003,new LegacyExpressions(Map.of()),Map.of());
            String f=LegacyGeometryAdapter.fragment(fragment,new LegacyExpressions(Map.of()),Map.of(),java.util.List.of(0,1,3,6),shadow);
            assertEquals(!shadow,f.contains("1.0-gl_FragCoord.z"));
            assertTrue(v.contains("lumen_legacyNormal=Normal"));assertTrue(v.contains("vec4(10003,0,0,0)"));
            assertTrue(f.contains("location="+(shadow?2:3)+") out vec4 lumen_legacyOutput1"));
            try(var compiler=new com.mojang.blaze3d.vulkan.glsl.GlslCompiler();var compiledV=compiler.createIntermediary("entity.vsh",v,com.mojang.blaze3d.shaders.ShaderType.VERTEX);var compiledF=compiler.createIntermediary("entity.fsh",f,com.mojang.blaze3d.shaders.ShaderType.FRAGMENT)){
                assertEquals(compiledV.outputs().size(),compiledF.inputs().size());
                assertEquals(shadow?4:5,compiledF.outputs().size());
                com.mojang.blaze3d.vulkan.glsl.LumenOutputLocations.restore(compiledF,f);
            }
        }
        assertThrows(java.io.IOException.class,()->LegacyGeometryAdapter.fragment(fragment,new LegacyExpressions(Map.of()),Map.of(),java.util.List.of(0,3),false));
    }
}
