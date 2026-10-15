package org.enyo.lumen.client.render;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class ShaderBinaryCacheTest {
    @TempDir Path directory;
    @Test void computeDiskReuseAndDamageRecovery()throws Exception{
        var cache=new ShaderBinaryCache(directory);
        String source="#version 450\nlayout(local_size_x=2,local_size_y=1,local_size_z=1) in;void main(){}";
        var first=cache.compileCompute("first",source);
        var second=new ShaderBinaryCache(directory).compileCompute("second",source);
        try{assertEquals(first,second);assertArrayEquals(new int[]{2,1,1},ComputeCompiler.localSize(second));}
        finally{org.lwjgl.system.MemoryUtil.memFree(first);org.lwjgl.system.MemoryUtil.memFree(second);}
        Path file;try(var files=Files.list(directory)){file=files.findFirst().orElseThrow();}
        Files.write(file,new byte[80]);
        var rebuilt=cache.compileCompute("rebuild",source);
        try{assertEquals(2,cache.misses());assertArrayEquals(new int[]{2,1,1},ComputeCompiler.localSize(rebuilt));}
        finally{org.lwjgl.system.MemoryUtil.memFree(rebuilt);}
    }
    private static java.util.List<String> inputs(java.nio.ByteBuffer spirv)throws Exception{
        try(var module=new com.mojang.renderpearl.frontend.shaders.SPIRVModule(spirv,ShaderType.VERTEX)){
            return module.reflect().inputs().stream().map(variable->variable.name()).toList();
        }
    }
    @Test void diskReuseKeepsModulesIndependentAndRejectsDamagedData()throws Exception{
        String source="#version 450\nin vec3 Position;void main(){gl_Position=vec4(Position,1);}";
        var defines=net.minecraft.client.renderer.ShaderDefines.EMPTY;var vertex=org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage.VERTEX;
        var firstCache=new ShaderBinaryCache(directory);
        var first=firstCache.compile("first",source,vertex,defines);
        assertEquals(1,firstCache.misses());
        var secondCache=new ShaderBinaryCache(directory);
        var second=secondCache.compile("second",source,vertex,defines);
        assertEquals(1,secondCache.hits());
        byte before=second.get(0);first.put(0,(byte)0);assertEquals(before,second.get(0));
        assertEquals(java.util.List.of("Position"),inputs(second));
        org.lwjgl.system.MemoryUtil.memFree(first);
        Path cached;try(var files=Files.list(directory)){cached=files.findFirst().orElseThrow();}
        Files.write(cached,new byte[64]);
        assertEquals(java.util.List.of("Position"),inputs(secondCache.compile("rebuilt",source,vertex,defines)));assertEquals(1,secondCache.misses());
        org.lwjgl.system.MemoryUtil.memFree(secondCache.compile("changed",source.replace("Position,1","Position*2,1"),vertex,defines));assertEquals(2,secondCache.misses());
        // 26.3 passes defines as compiler macros, so they are part of the key rather than the source text.
        var flagged=net.minecraft.client.renderer.ShaderDefines.builder().define("LUMEN_TEST").build();
        org.lwjgl.system.MemoryUtil.memFree(secondCache.compile("defined",source,vertex,flagged));assertEquals(3,secondCache.misses());
    }
}