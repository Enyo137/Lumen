package org.enyo.lumen.client.render;

import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Minecraft's currently loaded shader sources (resource packs applied). Minecraft 26.2 expands
 * {@code #moj_import} includes when it loads shaders, so these texts are complete.
 */
public final class LumenIncludes {
    private LumenIncludes(){}

    /** Minecraft's current shader sources, or null before the shader manager exists. */
    public static ShaderSource liveSources(){
        var client=Minecraft.getInstance();
        var manager=client==null?null:client.getShaderManager();
        return manager==null?null:manager::getShader;
    }
    /** A native core shader's text, or null when it is not loaded. */
    public static String nativeShader(Identifier id,ShaderType type){
        var client=Minecraft.getInstance();
        var manager=client==null?null:client.getShaderManager();
        return manager==null?null:manager.getShader(id,type);
    }
}
