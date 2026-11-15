package org.enyo.lumen.client.render;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Minecraft 26.3 shares shader code through {@code #include <minecraft:...>} files resolved by
 * shaderc. Lumen adapts native shaders that use them, so it keeps its own copy of the include
 * text: Minecraft closes its include buffers on every resource reload, while Lumen compiles on a
 * worker pool that may still be running.
 */
public final class LumenIncludes {
    private static final Pattern INCLUDE=Pattern.compile("(?m)^\\h*#\\h*include\\h*[<\"]([^>\"]+)[>\"]");
    private static volatile Map<String,String> texts=Map.of();
    private static volatile com.mojang.renderpearl.api.pipeline.ShaderSource configs;
    private LumenIncludes(){}

    /** Minecraft's loaded shader sources; 26.3 no longer exposes them through ShaderManager. */
    public static void configs(com.mojang.renderpearl.api.pipeline.ShaderSource loaded){configs=loaded;}
    /** Minecraft's current shader sources (resource packs applied), or null before the first load. */
    public static com.mojang.renderpearl.api.pipeline.ShaderSource liveSources(){return configs;}
    /** A native core shader's text, or null when it is not loaded. Source strings outlive their include buffers. */
    public static String nativeShader(Identifier id,com.mojang.renderpearl.api.pipeline.ShaderType type){
        var current=configs;return current==null?null:current.getShader(id,type);
    }

    /** Called after resource reloads; compilations already running keep the snapshot they started with. */
    public static void reload(ResourceManager resources){
        var loaded=new HashMap<String,String>();
        ShaderManager.SHADER_INCLUDE_CONVERTER.listMatchingResources(resources).forEach((location,resource)->{
            try{loaded.put(ShaderManager.SHADER_INCLUDE_CONVERTER.fileToId(location).withSuffix(".glsl").toString(),resource.readAllAsString());}
            catch(IOException exception){org.enyo.lumen.client.LumenClient.LOGGER.warn("Lumen could not read shader include {}",location,exception);}
        });
        texts=Map.copyOf(loaded);
    }
    public static Map<String,String> snapshot(){return texts;}
    /** Resolves a requested include name the way Minecraft does (namespaced identifiers). */
    public static String resolve(Map<String,String> snapshot,String requested){
        var id=Identifier.tryParse(requested);
        return id==null?null:snapshot.get(id.toString());
    }
    /** The include texts a source can reach, for cache keys; a changed resource pack include changes the key. */
    public static String closure(Map<String,String> snapshot,String source){
        var seen=new TreeSet<String>();var pending=new java.util.ArrayDeque<String>();pending.add(source);
        while(!pending.isEmpty()){
            var matcher=INCLUDE.matcher(pending.removeFirst());
            while(matcher.find()){
                var id=Identifier.tryParse(matcher.group(1));String key=id==null?matcher.group(1):id.toString();
                if(seen.add(key)){String text=snapshot.get(key);if(text!=null)pending.add(text);}
            }
        }
        if(seen.isEmpty())return "";
        var result=new StringBuilder();
        for(String key:seen)result.append(key).append('\0').append(snapshot.getOrDefault(key,"<missing>")).append('\0');
        return result.toString();
    }
}
