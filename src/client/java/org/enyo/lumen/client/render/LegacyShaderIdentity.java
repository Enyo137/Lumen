package org.enyo.lumen.client.render;
import java.util.*;
import java.util.function.Supplier;
import java.nio.charset.StandardCharsets;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
/** Draw state can differ while shader code stays identical; reuse the native module cache. Thread-safe: sources are also built on the shader compile pool. */
final class LegacyShaderIdentity {
    private static final Map<String,Set<String>> interfaces=new WeakHashMap<>();
    private record Adapted(String input,String output){}
    private static final Map<String,Map<String,Adapted>> sources=new WeakHashMap<>();
    static String key(String generation,String role,RenderPipeline original,int materialId){
        var source=new StringBuilder(role).append('|').append(materialId).append('|').append(org.enyo.lumen.client.render.PipelineShaders.vertex(original));
        source.append('|').append(new TreeSet<>(original.getShaderDefines().flags())).append('|').append(new TreeMap<>(original.getShaderDefines().values()));
        for(var format:original.getVertexFormatBindings())source.append('|').append(format==null?"null":format.getVertexSize()+":"+format.getElements());
        try{return generation+"/shared_"+HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(source.toString().getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static Set<String> inputs(String key,Supplier<Set<String>> compile){
        synchronized(interfaces){var cached=interfaces.get(key);if(cached!=null)return cached;}
        var result=Set.copyOf(compile.get());
        synchronized(interfaces){var raced=interfaces.putIfAbsent(key,result);return raced==null?result:raced;}
    }
    static String source(String key,String stage,Supplier<String> adapt){return source(key,stage,null,adapt);}
    static String source(String key,String stage,String input,Supplier<String> adapt){
        synchronized(sources){var cached=sources.computeIfAbsent(key,ignored->new HashMap<>()).get(stage);if(cached!=null&&Objects.equals(cached.input,input))return cached.output;}
        // Adapt outside the lock; a concurrent duplicate produces the same text.
        String output=adapt.get();
        synchronized(sources){sources.computeIfAbsent(key,ignored->new HashMap<>()).put(stage,new Adapted(input,output));}
        return output;
    }
}
