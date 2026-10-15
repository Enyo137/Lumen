package org.enyo.lumen.client.render;
import java.util.*;
import java.util.function.Supplier;
import java.nio.charset.StandardCharsets;
import com.mojang.blaze3d.pipeline.RenderPipeline;
/** Draw state can differ while shader code stays identical; reuse the native module cache. */
final class LegacyShaderIdentity {
    private static final Map<String,Set<String>> interfaces=new WeakHashMap<>();
    private record Adapted(String input,String output){}
    private static final Map<String,Map<String,Adapted>> sources=new WeakHashMap<>();
    static String key(String generation,String role,RenderPipeline original,int materialId){
        var source=new StringBuilder(role).append('|').append(materialId).append('|').append(original.getVertexShader());
        source.append('|').append(new TreeSet<>(original.getShaderDefines().flags())).append('|').append(new TreeMap<>(original.getShaderDefines().values()));
        for(var format:original.getVertexFormatBindings())source.append('|').append(format==null?"null":format.getVertexSize()+":"+format.getElements());
        try{return generation+"/shared_"+HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(source.toString().getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static Set<String> inputs(String key,Supplier<Set<String>> compile){return interfaces.computeIfAbsent(key,ignored->Set.copyOf(compile.get()));}
    static String source(String key,String stage,Supplier<String> adapt){return source(key,stage,null,adapt);}
    static String source(String key,String stage,String input,Supplier<String> adapt){
        var variants=sources.computeIfAbsent(key,ignored->new HashMap<>());var cached=variants.get(stage);
        if(cached!=null&&Objects.equals(cached.input,input))return cached.output;
        String output=adapt.get();variants.put(stage,new Adapted(input,output));return output;
    }
}
