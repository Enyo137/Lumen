package org.enyo.lumen.client.render;

import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class LumenIncludes {
    private LumenIncludes(){}

    public static ShaderSource liveSources(){
        var client=Minecraft.getInstance();
        var manager=client==null?null:client.getShaderManager();
        return manager==null?null:manager::getShader;
    }

    public static String nativeShader(Identifier id,ShaderType type){
        var client=Minecraft.getInstance();
        var manager=client==null?null:client.getShaderManager();
        return manager==null?null:manager.getShader(id,type);
    }
}
