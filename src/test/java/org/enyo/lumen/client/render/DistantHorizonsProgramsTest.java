package org.enyo.lumen.client.render;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
import com.mojang.blaze3d.vulkan.glsl.SpvVariable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import org.enyo.lumen.client.pack.LegacyDrawPrograms;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The installed packs' DH programs, translated for DH's Vulkan LOD buffers, compile and link like Iris's. */
class DistantHorizonsProgramsTest {
    private static final Path DOWNLOADS=Path.of(System.getProperty("user.home"),"Downloads");
    private static final Path MODRINTH=Path.of(System.getProperty("user.home"),"AppData/Roaming/ModrinthApp/profiles/1.21.8/shaderpacks");
    @BeforeAll static void enableMacros(){System.setProperty("lumen.distantHorizonsMacros","true");}
    @AfterAll static void disableMacros(){System.clearProperty("lumen.distantHorizonsMacros");}

    @ParameterizedTest
    @ValueSource(strings={"Solas Shader V3.7b","ComplementaryReimagined_r5.9.3.zip","Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip"})
    void distantHorizonsProgramsCompileAndLink(String name)throws Exception{
        Path folder=Files.exists(DOWNLOADS.resolve(name))?DOWNLOADS:MODRINTH;
        Assumptions.assumeTrue(Files.exists(folder.resolve(name)),"Pack not installed: "+name);
        NativeShaderPack pack=new ShaderPackRepository(folder).load(name);
        assertEquals(List.of(),pack.legacy().runtimeBlockers());
        String terrain=LegacyDrawPrograms.select(pack.legacy(),"dh_terrain"),water=LegacyDrawPrograms.select(pack.legacy(),"dh_water");
        assertEquals("dh_terrain",terrain);assertEquals("dh_water",water);
        try(var compiler=new GlslCompiler()){
            for(String program:List.of(terrain,water)){
                var draw=new LegacyDraw(pack,program,LegacyDrawPrograms.outputs(pack.legacy(),List.of(program)),false,false,-1,program.equals(water)?17:8);
                String vertex=DistantHorizonsRenderer.vertexSource(pack,draw),fragment=DistantHorizonsRenderer.fragmentSource(draw);
                try(var v=compiler.createIntermediary(program+".vsh",vertex,ShaderType.VERTEX);var f=compiler.createIntermediary(program+".fsh",fragment,ShaderType.FRAGMENT)){
                    var inputs=v.inputs().stream().map(SpvVariable::name).collect(Collectors.toSet());
                    assertTrue(inputs.contains("lumen_dhPosition"),program+" ignores DH positions: "+inputs);
                    var supplied=v.outputs().stream().map(SpvVariable::name).collect(Collectors.toSet());
                    var consumed=f.inputs().stream().map(SpvVariable::name).filter(input->!input.startsWith("gl_")).collect(Collectors.toSet());
                    assertTrue(supplied.containsAll(consumed),program+" fragment inputs without a vertex output: "+consumed.stream().filter(input->!supplied.contains(input)).toList());
                }
            }
        }
        // Composites now read real LOD depth instead of an always-empty texture.
        var sources=pack.passes().stream().flatMap(pass->pass.inputs().values().stream()).map(NativeShaderPack.Input::source).collect(Collectors.toSet());
        assertTrue(sources.contains("DistantDepth")||sources.contains("DistantOpaqueDepth"),"No pass samples dhDepthTex: "+sources);
    }

    /** DISTANT_HORIZONS also enables LOD blending in every composite and gbuffer program. */
    @ParameterizedTest
    @ValueSource(strings={"Solas Shader V3.7b","ComplementaryReimagined_r5.9.3.zip","Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip"})
    void distantHorizonsBranchesOfOtherProgramsCompile(String name)throws Exception{
        Path folder=Files.exists(DOWNLOADS.resolve(name))?DOWNLOADS:MODRINTH;
        Assumptions.assumeTrue(Files.exists(folder.resolve(name)),"Pack not installed: "+name);
        NativeShaderPack pack=new ShaderPackRepository(folder).load(name);
        assertTrue(pack.passes().size()>5,"Expected the pack's composite chain: "+pack.passes().size());
        var failures=new ArrayList<String>();
        try(var compiler=new GlslCompiler()){
            for(var pass:pack.passes())if(pass.compute()==null)for(var stage:Map.of(ShaderType.VERTEX,pass.vertexSource(),ShaderType.FRAGMENT,pass.fragmentSource()).entrySet()){
                try(var ignored=compiler.createIntermediary(pass.name(),StorageShader.decorate(stage.getValue(),pack,null),stage.getKey())){}
                catch(Exception e){failures.add(pass.name()+" "+stage.getKey()+": "+e.getMessage());}
            }
            for(String file:pack.legacy().programs().keySet())if(file.startsWith("gbuffers_")&&file.endsWith(".fsh")){
                String program=file.substring(0,file.length()-4);if(!program.equals(LegacyDrawPrograms.select(pack.legacy(),program)))continue;
                var draw=new LegacyDraw(pack,program,LegacyDrawPrograms.outputs(pack.legacy(),List.of(program)),false,false,-1,0);
                try(var ignored=compiler.createIntermediary(program,draw.fragmentSource(),ShaderType.FRAGMENT)){}
                catch(Exception e){failures.add(program+": "+e.getMessage());}
            }
        }
        assertEquals(List.of(),failures);
    }
}
