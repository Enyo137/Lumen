package com.mojang.blaze3d.vulkan.glsl;

import java.nio.file.Path;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.junit.jupiter.api.Test;
import com.mojang.blaze3d.vulkan.glsl.*;import com.mojang.renderpearl.util.*;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import org.enyo.lumen.client.render.*;
import static org.junit.jupiter.api.Assertions.*;

class TranslucentCompilationTest {
    @Test void compilesEveryLayeredRefractionPassAndWaterVertexHook()throws Exception {
        var pack=new ShaderPackRepository(Path.of("examples")).load("Lumen-Water");
        try(var compiler=new GlslCompiler()){
            for(var pass:pack.passes())try(var shader=compiler.createIntermediary(pass.name(),pass.fragmentSource(),ShaderType.FRAGMENT)){assertFalse(shader.outputs().isEmpty());}
            String nativeVertex="""
                #version 450
                in vec3 Position;in vec2 UV0;
                const mat4 ProjMat=mat4(1),ModelViewMat=mat4(1),u_ProjectionMatrix=mat4(1),u_ModelViewMatrix=mat4(1);
                vec3 LumenTerrainPosition;vec2 LumenTerrainUV;
                void main(){LumenTerrainPosition=Position;LumenTerrainUV=UV0;gl_Position=vec4(Position,1);}
                """;
            for(boolean sodium:new boolean[]{false,true})try(var shader=compiler.createIntermediary("water vertex",TerrainProgram.deform(nativeVertex,pack.translucent().accumulation().vertexSource(),sodium),ShaderType.VERTEX)){assertTrue(shader.samplers().stream().anyMatch(s->s.name().equals("LumenMaterialTexture")));}
        }
    }
    @Test void compilesWaterAndNearestSurfaceWithIndependentInterfaces()throws Exception {
        var pack=new ShaderPackRepository(Path.of("examples")).load("Lumen-Water");
        for(boolean surface:new boolean[]{false,true}) {
            var spec=surface?pack.translucent().surface():pack.translucent().accumulation();
            String source=PbrShader.decorate(TranslucentShader.decorate(TerrainProgram.defineFragment(spec.fragmentSource(),false,"translucent"),surface),true);
            try(var compiler=new GlslCompiler();var fragment=compiler.createIntermediary("water interface",source,ShaderType.FRAGMENT)) {
                assertEquals(4,fragment.outputs().size());
                var names=fragment.samplers().stream().map(SpvSampler::name).toList();
                assertTrue(names.contains("LumenOpaqueColor"));assertTrue(names.contains("LumenOpaqueDepth"));
            }
        }
    }
}
