package org.enyo.lumen.client.render;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.glsl.GlslCompiler;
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
    @Test void diskReuseKeepsModulesIndependentAndRejectsDamagedData()throws Exception{
        String source="#version 450\nin vec3 Position;void main(){gl_Position=vec4(Position,1);}";
        var firstCache=new ShaderBinaryCache(directory);
        try(var compiler=new GlslCompiler();var first=firstCache.compile(compiler,"first",source,ShaderType.VERTEX)){
            assertEquals(1,firstCache.misses());
            var secondCache=new ShaderBinaryCache(directory);
            try(var second=secondCache.compile(compiler,"second",source,ShaderType.VERTEX)){
                assertEquals(1,secondCache.hits());assertEquals(first.inputs(),second.inputs());
                byte before=second.spirv().get(0);first.spirv().put(0,(byte)0);assertEquals(before,second.spirv().get(0));
            }
            Path cached;try(var files=Files.list(directory)){cached=files.findFirst().orElseThrow();}
            Files.write(cached,new byte[64]);
            try(var rebuilt=secondCache.compile(compiler,"rebuilt",source,ShaderType.VERTEX)){assertEquals(1,secondCache.misses());assertEquals(1,rebuilt.inputs().size());}
            try(var changed=secondCache.compile(compiler,"changed",source.replace("Position,1","Position*2,1"),ShaderType.VERTEX)){assertEquals(2,secondCache.misses());}
        }
    }
}
