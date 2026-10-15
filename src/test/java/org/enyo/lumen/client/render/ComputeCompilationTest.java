package org.enyo.lumen.client.render;

import java.nio.file.Path;
import org.enyo.lumen.client.pack.ShaderPackRepository;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;
import static org.junit.jupiter.api.Assertions.*;

class ComputeCompilationTest {
    @Test void compilesDistantExampleWithCanonicalStorageBindings()throws Exception{
        var pack=new ShaderPackRepository(Path.of("examples")).load("Lumen-Engine");
        String source=GeometryProgram.defines(pack.geometry().get("distantTerrain").fragmentSource(),GeometryStage.DISTANT,false);
        var inputs=com.mojang.blaze3d.vulkan.glsl.LumenTerrainReflection.inputs(StorageShader.decorate(source,pack,null),2,GeometryProgram.INPUTS);
        assertTrue(inputs.contains("LumenGeometryPosition"));assertTrue(inputs.contains("LumenGeometryViewPosition"));
    }
    @Test void compilesCanonicalBlockAndEnvironmentPrograms()throws Exception {
        var pack=new ShaderPackRepository(Path.of("examples")).load("Lumen-Engine");
        for(var pass:pack.passes())if(pass.compute()!=null){
            var spirv=ComputeCompiler.compile(pass.name(),StorageShader.decorate(pass.compute().source(),pack,pass.compute()));
            try{assertTrue(spirv.remaining()>100);}finally{MemoryUtil.memFree(spirv);}
        }
    }
    @Test void compilesRealVoxelAndFloodFillProgramsWith512Invocations()throws Exception {
        var pack=new ShaderPackRepository(Path.of("examples")).load("Lumen-Voxels");
        for(var pass:pack.passes())if(pass.compute()!=null) {
            var spirv=ComputeCompiler.compile(pass.name(),StorageShader.decorate(pass.compute().source(),pack,pass.compute()));
            try {assertArrayEquals(new int[]{8,8,8},ComputeCompiler.localSize(spirv));}
            finally {MemoryUtil.memFree(spirv);}
        }
    }
    @Test void rejectsInvalidComputeGlsl() {
        assertThrows(IllegalArgumentException.class,()->ComputeCompiler.compile("invalid","#version 450\nlayout(local_size_x=8) in; void main(){ not_a_function(); }"));
    }
}
