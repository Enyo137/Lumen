package org.enyo.lumen.client.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.*;

/**
 * Iris feature flags ({@code iris.features.required} / {@code iris.features.optional} in
 * shaders.properties). Like Iris, each supported optional flag becomes an
 * {@code IRIS_FEATURE_<flag>} macro in every program, and a required flag Lumen cannot run
 * blocks the pack with a readable reason instead of failing somewhere inside it.
 *
 * <p>Only flags whose behaviour Lumen actually implements are supported; packs keep their
 * fallback paths for the rest ({@code FADE_VARIABLE}'s chunk-fade attribute,
 * {@code REVERSED_CULLING}'s shadow culling mode, {@code CAN_DISABLE_WEATHER}).
 */
public final class IrisFeatures {
    private IrisFeatures() { }
    /**
     * Implemented: storage buffers ({@code bufferObject.N}), custom images ({@code image.*}),
     * compute programs, gbuffers_entities_translucent / gbuffers_block_translucent, terrain
     * {@code at_midBlock.w} emission, {@code blend.<program>.<buffer>}, shadowtex0HW/1HW
     * comparison samplers and shadowcolor0-7.
     */
    static final Set<String> SUPPORTED=Set.of("SSBO","CUSTOM_IMAGES","COMPUTE_SHADERS","ENTITY_TRANSLUCENT",
        "BLOCK_EMISSION_ATTRIBUTE","PER_BUFFER_BLENDING","SEPARATE_HARDWARE_SAMPLERS","HIGHER_SHADOWCOLOR");
    /** Iris spells this flag with one L; packs written against the documentation may use two. */
    private static final Set<String> TESSELLATION=Set.of("TESSELATION_SHADERS","TESSELLATION_SHADERS");

    public static boolean supported(String flag){
        if(SUPPORTED.contains(flag))return true;
        // Without a device (tests, early menus) assume support; compilation still reports a GPU
        // that lacks tessellation. With a device, follow what it can actually execute.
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
    /** {@code #define IRIS_FEATURE_<flag>} for each supported optional flag, in declaration order. */
    public static String macros(Map<String,String> properties){
        var text=new StringBuilder();
        for(String flag:flags(properties,"iris.features.optional"))if(supported(flag))text.append("#define IRIS_FEATURE_").append(flag).append('\n');
        return text.toString();
    }
    /** Required flags this Lumen build cannot run; the pack must not activate while any remain. */
    public static List<String> missingRequired(Map<String,String> properties){
        return flags(properties,"iris.features.required").stream().filter(flag->!supported(flag)).toList();
    }
}
