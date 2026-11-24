package com.mojang.blaze3d.vulkan.glsl;

import com.mojang.blaze3d.shaders.ShaderType;
import java.util.Set;
import java.util.stream.Collectors;

/** Package bridge for Minecraft's non-public SPIR-V reflection records. */
public final class LumenTerrainReflection {
    private LumenTerrainReflection() { }
    public static Set<String> inputs(String source, int outputCount) {
        return inputs(source, outputCount, org.enyo.lumen.client.render.TerrainProgram.INPUTS);
    }
    public static Set<String> inputs(String source, int outputCount, Set<String> allowed) {
        try (var compiler = new GlslCompiler();
             var fragment = com.mojang.blaze3d.systems.RenderSystem.tryGetDevice()==null?
                 compiler.createIntermediary("Lumen terrain interface", source, ShaderType.FRAGMENT):
                 org.enyo.lumen.client.render.ShaderBinaryCache.runtime().compile(compiler,"Lumen terrain interface",source,ShaderType.FRAGMENT)) {
            if (fragment.outputs().size() != outputCount) {
                throw new IllegalArgumentException("Terrain fragment must declare " + outputCount + " outputs (scene color plus terrain targets).");
            }
            Set<String> inputs = fragment.inputs().stream().map(SpvVariable::name).collect(Collectors.toSet());
            if (!allowed.containsAll(inputs)) {
                throw new IllegalArgumentException("Unknown terrain varyings: " + inputs);
            }
            return Set.copyOf(inputs);
        } catch (ShaderCompileException exception) {
            if(Boolean.getBoolean("lumen.backgroundTest"))try{java.nio.file.Files.createDirectories(java.nio.file.Path.of(".work"));java.nio.file.Files.writeString(java.nio.file.Path.of(".work/failed-terrain-fragment.glsl"),source);}catch(java.io.IOException ignored){}
            throw new IllegalArgumentException("Invalid terrain fragment: " + exception.getMessage(), exception);
        }
    }
}
