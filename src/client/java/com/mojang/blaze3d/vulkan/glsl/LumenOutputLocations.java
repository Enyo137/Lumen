package com.mojang.blaze3d.vulkan.glsl;

import java.util.*;
import java.util.regex.Pattern;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;

public final class LumenOutputLocations {
    private LumenOutputLocations() {}
    private static final Pattern COMMENTS = Pattern.compile("/\\*[\\s\\S]*?\\*/|//[^\\r\\n]*");
    private static final Pattern OUTPUT_LAYOUT = Pattern.compile(
            "layout\\s*\\([^)]*\\blocation\\s*=\\s*(\\d+)[^)]*\\)\\s*(?:(?:flat|smooth|noperspective|centroid|sample)\\s+)*out\\s+(?:(?:lowp|mediump|highp)\\s+)?\\w+\\s+(\\w+)");

    public static void restore(IntermediaryShaderModule module, String source) {
        var locations = new HashMap<String,Integer>();
        var matcher = OUTPUT_LAYOUT.matcher(activeSource(module.name(), source));
        while(matcher.find()) locations.put(matcher.group(2),Integer.parseInt(matcher.group(1)));
        var data = module.spirv().asIntBuffer();
        var used = new HashSet<Integer>();
        for (var output : module.outputs()) {
            Integer location = locations.get(output.name());
            if (location != null) {
                if (location < 0 || location >= module.outputs().size() || !used.add(location)) throw new IllegalArgumentException("Native fragment outputs must fill consecutive locations from zero: "+module.name()+" declared "+locations+", reflected "+module.outputs().stream().map(o->o.name()).toList());
                data.put(output.locationOffset(),location);
            }
            else if (module.outputs().size() > 1) throw new IllegalArgumentException("Native MRT outputs need explicit layout(location=...): " + output.name());
        }
    }

    private static final Pattern MACRO_LOCATION = Pattern.compile("layout\\s*\\([^)]*\\blocation\\s*=\\s*[A-Za-z_]");

    private static boolean needsPreprocessing(String stripped) {
        if (MACRO_LOCATION.matcher(stripped).find()) return true;
        if (!stripped.contains("#if")) return false;
        var names = new HashSet<String>();
        var matcher = OUTPUT_LAYOUT.matcher(stripped);
        while (matcher.find()) if (!names.add(matcher.group(2))) return true;
        return false;
    }

    /**
     * The source as the compiler saw it: comments removed and, when there are conditionals, run through shaderc's
     * preprocessor so declarations in inactive #if/#ifdef branches can't override the active ones (macros in
     * layout qualifiers get expanded too). Falls back to the comment-stripped text if preprocessing fails.
     */
    static String activeSource(String name, String source) {
        String stripped = COMMENTS.matcher(source).replaceAll("");
        // Preprocessing costs a shaderc run, and this runs on every load, cache hits included, so only do it when
        // the plain text is ambiguous: a location that isn't a literal, or an output declared more than once under #if.
        if (!needsPreprocessing(stripped)) return stripped;
        long compiler = Shaderc.shaderc_compiler_initialize(), options = Shaderc.shaderc_compile_options_initialize(), result = 0;
        var text = MemoryUtil.memUTF8(source, false);
        var file = MemoryUtil.memUTF8(name == null ? "shader.frag" : name);
        var entry = MemoryUtil.memUTF8("main");
        try {
            Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_2);
            result = Shaderc.shaderc_compile_into_preprocessed_text(compiler, text, Shaderc.shaderc_glsl_fragment_shader, file, entry, options);
            if (result == 0 || Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) return stripped;
            var bytes = Shaderc.shaderc_result_get_bytes(result);
            return bytes == null ? stripped : MemoryUtil.memUTF8(bytes);
        } finally {
            if (result != 0) Shaderc.shaderc_result_release(result);
            Shaderc.shaderc_compile_options_release(options);
            Shaderc.shaderc_compiler_release(compiler);
            MemoryUtil.memFree(text); MemoryUtil.memFree(file); MemoryUtil.memFree(entry);
        }
    }
}
