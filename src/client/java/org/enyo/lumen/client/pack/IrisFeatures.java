package org.enyo.lumen.client.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.*;

public final class IrisFeatures {
    private IrisFeatures() { }

    static final Set<String> SUPPORTED=Set.of("SSBO","CUSTOM_IMAGES","COMPUTE_SHADERS","ENTITY_TRANSLUCENT",
        "BLOCK_EMISSION_ATTRIBUTE","PER_BUFFER_BLENDING","SEPARATE_HARDWARE_SAMPLERS","HIGHER_SHADOWCOLOR");

    private static final Set<String> TESSELLATION=Set.of("TESSELATION_SHADERS","TESSELLATION_SHADERS");

    public static boolean supported(String flag){
        if(SUPPORTED.contains(flag))return true;

        if(TESSELLATION.contains(flag))return RenderSystem.tryGetDevice()==null||StandardMacros.extensions().contains("GL_ARB_tessellation_shader");
        return false;
    }
    static List<String> flags(Map<String,String> properties,String key){
        String value=properties.get(key);
        if(value==null||value.isBlank())return List.of();
        var result=new ArrayList<String>();
        for(String flag:value.strip().split("\\s+"))if(!result.contains(flag.toUpperCase(Locale.ROOT)))result.add(flag.toUpperCase(Locale.ROOT));
        return result;
    }

    public static String macros(Map<String,String> properties){
        var text=new StringBuilder();
        for(String flag:flags(properties,"iris.features.optional"))if(supported(flag))text.append("#define IRIS_FEATURE_").append(flag).append('\n');
        return text.toString();
    }

    public static List<String> missingRequired(Map<String,String> properties){
        return flags(properties,"iris.features.required").stream().filter(flag->!supported(flag)).toList();
    }
}
