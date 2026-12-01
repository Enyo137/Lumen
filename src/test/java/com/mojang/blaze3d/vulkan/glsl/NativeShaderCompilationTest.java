package com.mojang.blaze3d.vulkan.glsl;

import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import static org.junit.jupiter.api.Assertions.*;

class NativeShaderCompilationTest {
    @Test void canonicalMaterialAndBakedSurfaceLookupCompile()throws Exception {
        var pack=new ShaderPackRepository(Path.of("examples")).load("Lumen-Engine");
        String source=org.enyo.lumen.client.render.StorageShader.decorate(org.enyo.lumen.client.render.PbrShader.decorate(org.enyo.lumen.client.render.TerrainProgram.defineFragment(pack.terrain().fragmentSource(),false,"solid"),true),pack,null);
        try(var compiler=new GlslCompiler();var shader=compiler.createIntermediary("canonical terrain",source,ShaderType.FRAGMENT)){
            assertEquals(2,shader.outputs().size());assertTrue(shader.samplers().stream().anyMatch(s->s.name().equals("LumenVolume_lumen_quad_data")));
        }
    }
    @Test void pbrGeometryAndTerrainCompileWithMaterialSamplersAndTangentHelpers()throws Exception {
        var pack=new ShaderPackRepository(Path.of("examples")).load("Lumen-PBR");
        try(var compiler=new GlslCompiler()) {
            for(boolean terrain:new boolean[]{false,true}) {
                String source=terrain ? org.enyo.lumen.client.render.TerrainProgram.defineFragment(pack.terrain().fragmentSource(),false,"solid")
                        :org.enyo.lumen.client.render.GeometryProgram.defines(pack.geometry().get("entity").fragmentSource(),org.enyo.lumen.client.render.GeometryStage.ENTITY,false);
                source=org.enyo.lumen.client.render.PbrShader.decorate(source,true);
                var inputs=LumenTerrainReflection.inputs(source,6,terrain ? org.enyo.lumen.client.render.TerrainProgram.INPUTS:org.enyo.lumen.client.render.GeometryProgram.INPUTS);
                assertFalse(inputs.isEmpty());
                try(var fragment=compiler.createIntermediary("pbr.frag",source,ShaderType.FRAGMENT)) {
                    assertEquals(6,fragment.outputs().size());
                    assertTrue(fragment.samplers().stream().map(SpvSampler::name).collect(Collectors.toSet()).containsAll(Set.of("LumenMaterialTexture","LumenNormalTexture","LumenSpecularTexture")));
                    LumenOutputLocations.restore(fragment,source);
                }
            }
        }
    }
    @Test void geometryStagesCompileWithMatchingNativeInterfacesAndMrt() throws Exception {
        var pack = new ShaderPackRepository(Path.of("examples")).load("Lumen-Geometry");
        String nativeVertex = """
                #version 450
                in vec3 Position; in vec4 Color; in vec2 UV0; in ivec2 UV2; in vec3 Normal;
                const mat4 ModelViewMat=mat4(1); const vec3 ModelOffset=vec3(0);
                vec4 overlayColor=vec4(0,0,0,1);
                out vec4 vertexColor;
                out vec2 texCoord0;
                void main(){gl_Position=ModelViewMat*vec4(Position,1);vertexColor=Color;texCoord0=UV0;}
                """;
        try (var compiler = new GlslCompiler()) {
            for (var stage : java.util.List.of(org.enyo.lumen.client.render.GeometryStage.ENTITY,org.enyo.lumen.client.render.GeometryStage.BLOCK_ENTITY,org.enyo.lumen.client.render.GeometryStage.HAND)) for (boolean block : new boolean[]{false,true}) {
                String fragment = org.enyo.lumen.client.render.GeometryProgram.defines(pack.geometry().get(stage.key).fragmentSource(),stage,block);
                var inputs = LumenTerrainReflection.inputs(fragment,5,org.enyo.lumen.client.render.GeometryProgram.INPUTS);
                String vertex = org.enyo.lumen.client.render.GeometryProgram.adaptVertex(nativeVertex,block,inputs);
                try (var v=compiler.createIntermediary("geometry.vert",vertex,ShaderType.VERTEX);
                     var f=compiler.createIntermediary("geometry.frag",fragment,ShaderType.FRAGMENT)) {
                    assertEquals(inputs,v.outputs().stream().map(SpvVariable::name).collect(Collectors.toSet()));
                    assertEquals(5,f.outputs().size());
                    LumenOutputLocations.restore(f,fragment);
                    f.rebind(v.outputs().stream().map(SpvVariable::name).toList(),java.util.List.of("Sampler0", "Sampler2").stream()
                            .map(name -> new com.mojang.blaze3d.vulkan.VulkanBindGroupLayout.Entry(
                                    com.mojang.blaze3d.vulkan.VulkanBindGroupLayout.VulkanBindGroupEntryType.SAMPLED_IMAGE, name, null)).toList());
                    assertTrue(f.samplers().stream().anyMatch(s -> s.name().equals("Sampler0")));
                }
            }
        }
    }
    @Test void nativeMrtLocationsSurviveReflectionWhenAssignmentOrderDiffers() throws Exception {
        String source = "#version 450\nlayout(location=0) out vec4 color; layout(location=1) out vec4 diagnostic; void main(){diagnostic=vec4(1);color=vec4(0);}";
        try (var compiler = new GlslCompiler(); var f=compiler.createIntermediary("ordered.frag",source,ShaderType.FRAGMENT)) {
            LumenOutputLocations.restore(f,source);
            var data=f.spirv().asIntBuffer();
            for(var output:f.outputs()) assertEquals(output.name().equals("color") ? 0 : 1,data.get(output.locationOffset()));
        }
    }
    @Test void nativeMrtLocationsHandlePrecisionQualifiersAndIgnoreComments() throws Exception {
        String source = """
                #version 450
                layout(location=0) out highp vec4 color;
                layout(location=1) out mediump vec4 diagnostic;
                // layout(location=1) out vec4 color;
                /* layout(location=0) out vec4 diagnostic; */
                void main(){diagnostic=vec4(1);color=vec4(0);}
                """;
        try (var compiler = new GlslCompiler(); var f=compiler.createIntermediary("precision.frag",source,ShaderType.FRAGMENT)) {
            LumenOutputLocations.restore(f,source);
            var data=f.spirv().asIntBuffer();
            for(var output:f.outputs()) assertEquals(output.name().equals("color") ? 0 : 1,data.get(output.locationOffset()));
        }
    }
    @Test void nativeMrtLocationsExpandMacroLocationsWithoutConditionals() throws Exception {
        String source = """
                #version 450
                #define COLOR_LOC 0
                #define DIAG_LOC 1
                layout(location=COLOR_LOC) out vec4 color;
                layout(location=DIAG_LOC) out vec4 diagnostic;
                void main(){diagnostic=vec4(1);color=vec4(0);}
                """;
        try (var compiler = new GlslCompiler(); var f=compiler.createIntermediary("macro-loc.frag",source,ShaderType.FRAGMENT)) {
            LumenOutputLocations.restore(f,source);
            var data=f.spirv().asIntBuffer();
            for(var output:f.outputs()) assertEquals(output.name().equals("color") ? 0 : 1,data.get(output.locationOffset()));
        }
    }
    @Test void nativeMrtLocationsIgnoreInactivePreprocessorBranches() throws Exception {
        String source = """
                #version 450
                #define SWAP_OUTPUTS 0
                #define COLOR_LOCATION 0
                #if SWAP_OUTPUTS
                layout(location=1) out vec4 color;
                layout(location=0) out vec4 diagnostic;
                #else
                layout(location=COLOR_LOCATION) out vec4 color;
                layout(location=1) out vec4 diagnostic;
                #endif
                #ifdef NOT_DEFINED
                layout(location=1) out vec4 color;
                #endif
                void main(){diagnostic=vec4(1);color=vec4(0);}
                """;
        try (var compiler = new GlslCompiler(); var f=compiler.createIntermediary("branches.frag",source,ShaderType.FRAGMENT)) {
            LumenOutputLocations.restore(f,source);
            var data=f.spirv().asIntBuffer();
            for(var output:f.outputs()) assertEquals(output.name().equals("color") ? 0 : 1,data.get(output.locationOffset()));
        }
    }
    @Test void shadowCasterCompilesAsDepthOnlyWithMatchingCutoutUv() throws Exception {
        String nativeVertex = """
                #version 450
                in vec3 Position; in vec4 Color; in vec2 UV0; in ivec2 UV2;
                const ivec3 ChunkPosition=ivec3(0), CameraBlockPos=ivec3(0);
                const vec3 CameraOffset=vec3(0);
                out vec4 originalColor;
                void main(){gl_Position=vec4(Position,1);originalColor=Color;}
                """;
        try (var compiler=new GlslCompiler();
             var v=compiler.createIntermediary("shadow.vert",org.enyo.lumen.client.render.ShadowProgram.vertex(nativeVertex,false),ShaderType.VERTEX);
             var f=compiler.createIntermediary("shadow.frag",org.enyo.lumen.client.render.ShadowProgram.fragment(false,true),ShaderType.FRAGMENT)) {
            assertEquals(0,f.outputs().size());
            assertEquals("LumenTerrainUV",v.outputs().getFirst().name());
            assertEquals("LumenShadow",v.uniformBuffers().getFirst().name());
            assertEquals(v.outputs().getFirst().name(),f.inputs().getFirst().name());
        }
    }
    @Test void shadowReceiverExampleCompiles() throws Exception {
        var pack=new ShaderPackRepository(Path.of("examples")).load("Lumen-Shadows");
        try (var compiler=new GlslCompiler();
             var f=compiler.createIntermediary("shadow-post.frag",pack.fragmentSource(),ShaderType.FRAGMENT)) {
            assertEquals(2,f.outputs().size());
            assertTrue(f.uniformBuffers().stream().anyMatch(u->u.name().equals("LumenShadow")));
        }
    }
    @Test void terrainSubsetKeepsMatchingSpirvLocations() throws Exception {
        String fragment = """
                #version 450
                in vec2 LumenTerrainUV;
                layout(location=0) out vec4 scene;
                layout(location=1) out vec4 material;
                void main() { scene=vec4(LumenTerrainUV,0,1); material=scene; }
                """;
        var inputs = LumenTerrainReflection.inputs(fragment, 2);
        assertEquals(Set.of("LumenTerrainUV"), inputs);
        String vertex = """
                #version 450
                in vec3 Position; in vec4 Color; in vec2 UV0; in ivec2 UV2;
                const ivec3 ChunkPosition=ivec3(0), CameraBlockPos=ivec3(0);
                const vec3 CameraOffset=vec3(0);
                out vec4 originalColor;
                void main() { gl_Position=vec4(Position,1); originalColor=Color; }
                """;
        try (var compiler = new GlslCompiler();
             var v = compiler.createIntermediary("subset.vert", org.enyo.lumen.client.render.TerrainProgram.adaptVertex(vertex, false, inputs), ShaderType.VERTEX);
             var f = compiler.createIntermediary("subset.frag", fragment, ShaderType.FRAGMENT)) {
            assertEquals(1, v.outputs().size());
            f.rebind(v.outputs().stream().map(SpvVariable::name).toList(), java.util.List.of());
            assertEquals(v.spirv().asIntBuffer().get(v.outputs().getFirst().locationOffset()), f.spirv().asIntBuffer().get(f.inputs().getFirst().locationOffset()));
        }
    }
    @Test void rejectsUnknownGeometryVaryingsBeforeOpeningRenderPass() {
        String fragment = "#version 450\nin vec2 IrisUv; out vec4 scene; void main(){ scene=vec4(IrisUv,0,1); }";
        assertTrue(assertThrows(IllegalArgumentException.class, () -> LumenTerrainReflection.inputs(fragment, 1)).getMessage().contains("Unknown terrain varyings"));
    }
    @Test void rejectsGeometryOutputCountMismatch() {
        String fragment = "#version 450\nout vec4 scene; void main(){ scene=vec4(1); }";
        assertThrows(IllegalArgumentException.class, () -> LumenTerrainReflection.inputs(fragment, 2));
    }
    @Test void terrainInterfaceHasNoUnusedNativeVaryingsToShiftSpirvLocations() throws Exception {
        var pack = new ShaderPackRepository(Path.of("examples")).load("Lumen-Terrain");
        String nativeVertex = """
                #version 450
                in vec3 Position; in vec4 Color; in vec2 UV0; in ivec2 UV2;
                const ivec3 ChunkPosition=ivec3(0), CameraBlockPos=ivec3(0);
                const vec3 CameraOffset=vec3(0);
                out vec4 originalColor;
                out vec2 originalUv;
                void main() { gl_Position=vec4(Position,1.0); originalColor=Color; originalUv=UV0; }
                """;
        String vertex = org.enyo.lumen.client.render.TerrainProgram.adaptVertex(nativeVertex, false);
        try (var compiler = new GlslCompiler();
             var compiledVertex = compiler.createIntermediary("terrain.vert", vertex, ShaderType.VERTEX);
             var fragment = compiler.createIntermediary("terrain.frag", org.enyo.lumen.client.render.TerrainProgram.defineFragment(pack.terrain().fragmentSource(), false, "solid"), ShaderType.FRAGMENT)) {
            assertEquals(5, compiledVertex.outputs().size());
            assertEquals(5, fragment.inputs().size());
            assertEquals(compiledVertex.outputs().stream().map(v -> v.name()).collect(Collectors.toSet()), fragment.inputs().stream().map(v -> v.name()).collect(Collectors.toSet()));
            assertEquals(6, fragment.outputs().size());
            assertEquals(Set.of("Sampler0", "Sampler2"), fragment.samplers().stream().map(v -> v.name()).collect(Collectors.toSet()));
        }
    }
    @Test void graphPassesCompileWithMrtAndWorldUniforms() throws Exception {
        var pack = new ShaderPackRepository(Path.of("examples")).load("Lumen-Graph-Test");
        try (var compiler = new GlslCompiler()) {
            for (var pass : pack.passes()) {
                try (var vertex = compiler.createIntermediary(pass.name() + ".vert", pass.vertexSource(), ShaderType.VERTEX);
                     var fragment = compiler.createIntermediary(pass.name() + ".frag", pass.fragmentSource(), ShaderType.FRAGMENT)) {
                    assertEquals(pass.outputs().size(), fragment.outputs().size());
                    assertTrue(pass.inputs().keySet().containsAll(fragment.samplers().stream().map(s -> s.name()).toList()));
                }
            }
        }
    }
    @Test void exampleCompilesToVulkanSpirvWithExpectedBindings() throws Exception {
        var pack = new ShaderPackRepository(Path.of("examples")).load("Lumen-Example");
        try (var compiler = new GlslCompiler();
             var vertex = compiler.createIntermediary("final.vert", pack.vertexSource(), ShaderType.VERTEX);
             var fragment = compiler.createIntermediary("final.frag", pack.fragmentSource(), ShaderType.FRAGMENT)) {
            assertNotNull(vertex.spirv());
            assertNotNull(fragment.spirv());
            assertEquals(Set.of("SceneColor", "SceneDepth"), fragment.samplers().stream().map(s -> s.name()).collect(Collectors.toSet()));
            assertEquals("LumenFrame", fragment.uniformBuffers().getFirst().name());
            assertEquals(vertex.outputs().getFirst().name(), fragment.inputs().getFirst().name());
        }
    }
}
