package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.frontend.shaders.SPIRVModule;
import com.mojang.renderpearl.util.ShaderCompileException;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.renderer.ShaderDefines;
import org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage;

/** Reflection of authored fragment interfaces, used to adapt native vertex shaders to pack programs. */
public final class ShaderReflection {
    private ShaderReflection(){}
    public static Set<String> inputs(String source,int outputCount){return inputs(source,ShaderDefines.EMPTY,outputCount,TerrainProgram.INPUTS);}
    public static Set<String> inputs(String source,int outputCount,Set<String> allowed){return inputs(source,ShaderDefines.EMPTY,outputCount,allowed);}
    /** The fragment's varyings; validates its output count and that every varying is one Lumen can provide. */
    public static Set<String> inputs(String source,ShaderDefines defines,int outputCount,Set<String> allowed){
        try(var fragment=new SPIRVModule(compile(source,defines),ShaderType.FRAGMENT)){
            var reflection=fragment.reflect();
            if(reflection.outputs().size()!=outputCount){
                throw new IllegalArgumentException("Terrain fragment must declare "+outputCount+" outputs (scene color plus terrain targets).");
            }
            Set<String> inputs=reflection.inputs().stream().map(variable->variable.name()).collect(Collectors.toSet());
            if(!allowed.containsAll(inputs))throw new IllegalArgumentException("Unknown terrain varyings: "+inputs);
            return Set.copyOf(inputs);
        }catch(ShaderCompileException exception){
            if(Boolean.getBoolean("lumen.backgroundTest"))try{java.nio.file.Files.createDirectories(java.nio.file.Path.of(".work"));java.nio.file.Files.writeString(java.nio.file.Path.of(".work/failed-terrain-fragment.glsl"),source);}catch(java.io.IOException ignored){}
            throw new IllegalArgumentException("Invalid terrain fragment: "+exception.getMessage(),exception);
        }
    }
    /** Uses the binary cache in game; tests without a running client compile directly. */
    private static java.nio.ByteBuffer compile(String source,ShaderDefines defines)throws ShaderCompileException{
        if(com.mojang.blaze3d.systems.RenderSystem.tryGetDevice()==null)return LumenShaderCompiler.compile("Lumen terrain interface",source,Stage.FRAGMENT,defines,LumenIncludes.snapshot());
        return ShaderBinaryCache.runtime().compile("Lumen terrain interface",source,Stage.FRAGMENT,defines);
    }
}
