package com.mojang.blaze3d.vulkan.glsl;
import com.mojang.renderpearl.util.ShaderCompileException;

import org.enyo.lumen.client.pack.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.enyo.lumen.client.render.LegacyGraphicsStages;
import static org.junit.jupiter.api.Assertions.*;

class LegacyGraphicsStagesTest {
    @Test void ordinaryStagesKeepOverlayOutsideMaterialInterfaceBlock()throws Exception{
        String block="Data {vec2 texcoord;vec2 light;vec4 color;flat float id;flat mat3 basis;vec3 position;float fade;}";
        try(var vertex=LumenGraphicsCompiler.parse("vertex","#version 450\nout "+block+" v;out vec4 overlay;void main(){v.texcoord=vec2(1);v.light=vec2(1);v.color=vec4(1);v.id=1;v.basis=mat3(1);v.position=vec3(1);v.fade=1;overlay=vec4(1);gl_Position=vec4(0);}",LegacyShaderCompiler.Stage.VERTEX);
            var fragment=LumenGraphicsCompiler.parse("fragment","#version 450\nin vec4 overlay;in "+block+" f;layout(location=0) out vec4 color;void main(){color=f.color+overlay+vec4(f.texcoord+f.light,f.id,f.fade)+vec4(f.basis*f.position,1);}",LegacyShaderCompiler.Stage.FRAGMENT)){
            LumenStageInterfaces.link(List.of(vertex,fragment),List.of());
            var vertexOverlay=vertex.outputs().stream().filter(v->v.name().equals("overlay")).findFirst().orElseThrow();
            var fragmentOverlay=fragment.inputs().stream().filter(v->v.name().equals("overlay")).findFirst().orElseThrow();
            int location=vertex.spirv().asIntBuffer().get(vertexOverlay.locationOffset());
            assertEquals(9,location);
            assertEquals(location,fragment.spirv().asIntBuffer().get(fragmentOverlay.locationOffset()));
        }
    }
    @TempDir Path root;
    static final String VERTEX="#version 330\nout vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=ftransform();}";
    static final String CONTROL="""
        #version 400
        layout(vertices=3) out;
        in vec2 uv[];out vec2 tessUV[];
        uniform mat3 transform;
        void main(){tessUV[gl_InvocationID]=(transform*vec3(uv[gl_InvocationID],1)).xy;
        gl_out[gl_InvocationID].gl_Position=gl_in[gl_InvocationID].gl_Position;
        if(gl_InvocationID==0){gl_TessLevelOuter[0]=1;gl_TessLevelOuter[1]=1;gl_TessLevelOuter[2]=1;gl_TessLevelInner[0]=1;}}
        """;
    static final String EVALUATION="""
        #version 400
        layout(triangles,equal_spacing,ccw) in;
        in vec2 tessUV[];out vec2 geoUV;
        void main(){geoUV=tessUV[0]*gl_TessCoord.x+tessUV[1]*gl_TessCoord.y+tessUV[2]*gl_TessCoord.z;
        gl_Position=gl_in[0].gl_Position*gl_TessCoord.x+gl_in[1].gl_Position*gl_TessCoord.y+gl_in[2].gl_Position*gl_TessCoord.z;}
        """;
    static final String GEOMETRY="""
        #version 400
        layout(triangles) in;layout(triangle_strip,max_vertices=3) out;
        in vec2 geoUV[];out vec2 finalUV;
        void main(){for(int i=0;i<3;i++){finalUV=geoUV[i];gl_Position=gl_in[i].gl_Position;EmitVertex();}EndPrimitive();}
        """;
    @Test void loadsDimensionSpecificStagesAndLinksAllFiveStages()throws Exception{
        Path shaders=root.resolve("stages/shaders");Files.createDirectories(shaders.resolve("world-1"));
        Files.writeString(shaders.resolve("final.vsh"),VERTEX);Files.writeString(shaders.resolve("final.tcs"),CONTROL);
        Files.writeString(shaders.resolve("final.tes"),EVALUATION);Files.writeString(shaders.resolve("final.gsh"),GEOMETRY);
        Files.writeString(shaders.resolve("world-1/final.gsh"),GEOMETRY.replace("finalUV=geoUV[i]","finalUV=geoUV[i]*0.5"));
        Files.writeString(shaders.resolve("final.fsh"),"#version 330\nin vec2 finalUV;flat in float isPlants;void main(){gl_FragColor=vec4(finalUV,isPlants,1);}");
        for(String extension:List.of("vsh","fsh","tcs","tes"))Files.copy(shaders.resolve("final."+extension),shaders.resolve("world-1/final."+extension));
        Files.writeString(shaders.resolve("shaders.properties"),"uniform.mat3.transform=mat3(1)\n");
        var pack=new ShaderPackRepository(root).load("stages",Map.of(),"minecraft:the_nether");
        assertTrue(pack.legacy().runtimeBlockers().isEmpty(),pack.legacy().runtimeBlockers().toString());
        assertTrue(pack.legacy().programs().get("final.gsh").source().contains("0.5"));
        var extra=LegacyGraphicsStages.bridge(pack,"final",Map.of(),true,false);assertEquals(3,extra.size());
        var chain=new ArrayList<IntermediaryShaderModule>();
        try{
            chain.add(LumenGraphicsCompiler.parse("vertex",pack.passes().getLast().vertexSource(),LegacyShaderCompiler.Stage.VERTEX));
            for(var source:extra)chain.add(LumenGraphicsCompiler.parse(source.stage().name(),source.source(),source.stage()));
            chain.add(LumenGraphicsCompiler.parse("fragment",pack.passes().getLast().fragmentSource(),LegacyShaderCompiler.Stage.FRAGMENT));
            LumenStageInterfaces.link(chain,extra.stream().map(LegacyGraphicsStages.Source::stage).toList());
            assertFalse(extra.get(1).source().contains("lumen_original_stage_main"));
            assertTrue(extra.get(2).source().contains("gl_Position=saved;"));
            assertTrue(extra.get(2).source().contains("flat out float isPlants;"));
            assertTrue(extra.get(2).source().contains("{isPlants=float(0);lumen_emitVertex();}"));
        }finally{chain.forEach(IntermediaryShaderModule::close);}
    }
    @Test void interfaceBlocksMatchByBlockTypeAndMatricesReserveColumns()throws Exception{
        var vertex=LumenGraphicsCompiler.parse("vertex","#version 450\nout Payload{mat3 basis;vec2 uv;}v;void main(){v.basis=mat3(1);v.uv=vec2(0);gl_Position=vec4(0);}",LegacyShaderCompiler.Stage.VERTEX);
        var geometry=LumenGraphicsCompiler.parse("geometry","#version 450\nlayout(triangles) in;layout(triangle_strip,max_vertices=3) out;in Payload{mat3 basis;vec2 uv;}g[];out mat3 basis;out vec2 uv;void main(){basis=g[0].basis;uv=g[0].uv;gl_Position=gl_in[0].gl_Position;EmitVertex();}",LegacyShaderCompiler.Stage.GEOMETRY);
        var fragment=LumenGraphicsCompiler.parse("fragment","#version 450\nin mat3 basis;in vec2 uv;layout(location=0) out vec4 color;void main(){color=vec4(basis[0].xy+uv,0,1);}",LegacyShaderCompiler.Stage.FRAGMENT);
        try{LumenStageInterfaces.link(List.of(vertex,geometry,fragment),List.of(LegacyShaderCompiler.Stage.GEOMETRY));
            var uv=geometry.outputs().stream().filter(variable->variable.name().equals("uv")).findFirst().orElseThrow();
            assertEquals(3,geometry.spirv().asIntBuffer().get(uv.locationOffset()));
        }finally{vertex.close();geometry.close();fragment.close();}
    }
    @Test void missingTessellationPartnerBlocksActivation()throws Exception{
        Path shaders=root.resolve("broken/shaders");Files.createDirectories(shaders);
        Files.writeString(shaders.resolve("final.vsh"),VERTEX);Files.writeString(shaders.resolve("final.tcs"),CONTROL);
        Files.writeString(shaders.resolve("final.fsh"),"#version 330\nvoid main(){gl_FragColor=vec4(1);}");
        var pack=new ShaderPackRepository(root).load("broken");
        assertTrue(pack.legacy().runtimeBlockers().stream().anyMatch(reason->reason.contains("both .tcs and .tes")));
    }
    @Test void mismatchedInterfacesAreDiagnosed()throws Exception{
        try(var vertex=LumenGraphicsCompiler.parse("vertex","#version 450\nout vec3 value;void main(){value=vec3(1);gl_Position=vec4(0);}",LegacyShaderCompiler.Stage.VERTEX);
            var fragment=LumenGraphicsCompiler.parse("fragment","#version 450\nin vec2 value;layout(location=0) out vec4 color;void main(){color=vec4(value,0,1);}",LegacyShaderCompiler.Stage.FRAGMENT)){
            var failure=assertThrows(ShaderCompileException.class,()->LumenStageInterfaces.link(List.of(vertex,fragment),List.of()));
            assertTrue(failure.getMessage().contains("type mismatch"));
        }
    }
    @Test void geometryCompatibilityBuiltinsAndArrayNamesTranslate()throws Exception{
        var original=LegacyShaderCompiler.translate("compat.gsh","#version 330\nlayout(triangles) in;layout(triangle_strip,max_vertices=3) out;varying in vec3 Normal[];varying out vec3 result;void main(){for(int i=0;i<gl_VerticesIn;i++){result=Normal[i];gl_Position=gl_ProjectionMatrix*gl_PositionIn[i];EmitVertex();}EndPrimitive();}",LegacyShaderCompiler.Stage.GEOMETRY);
        assertTrue(original.varyings().containsKey("lumen_legacyVaryingNormal"));
        assertEquals("mat4",original.uniforms().get("lumen_gl_ProjectionMatrix"));
        assertTrue(original.source().contains("gl_in.length()"));
        String bridged=LegacyPostPrograms.bridge(original,false,new LegacyExpressions(Map.of()),Map.of(),true);
        try(var compiled=LumenGraphicsCompiler.parse("compat geometry",bridged,LegacyShaderCompiler.Stage.GEOMETRY)){assertNotNull(compiled.spirv());}
    }
}
