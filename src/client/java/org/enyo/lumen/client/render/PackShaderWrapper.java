package org.enyo.lumen.client.render;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PackShaderWrapper {

    static final List<String> ATTRIBUTES = List.of("Position", "Color", "UV0", "UV1", "UV2", "Normal");
    private static final Pattern VERSION = Pattern.compile("(?m)^\\h*#\\h*version[^\\r\\n]*\\R?");
    private static final Pattern INPUT = Pattern.compile(
            "(?m)^(\\h*)(?:layout\\s*\\([^)]*\\)\\s*)?(?:(?:flat|smooth|noperspective)\\s+)?in\\s+(\\w+)\\s+(" + String.join("|", ATTRIBUTES) + ")\\s*;");

    private PackShaderWrapper() {}

    public static String wrapVertex(String pack, String inputs) {
        Map<String, String> declared = new LinkedHashMap<>();
        Matcher input = INPUT.matcher(pack);
        StringBuilder globals = new StringBuilder();
        while (input.find()) {
            declared.put(input.group(3), input.group(2));
            input.appendReplacement(globals, Matcher.quoteReplacement(input.group(1) + input.group(2) + " " + input.group(3) + ";"));
        }
        input.appendTail(globals);

        StringBuilder defines = new StringBuilder("#define main lumen_pack_main\n");
        StringBuilder undefines = new StringBuilder("#undef main\n");
        for (String name : ATTRIBUTES) {
            defines.append("#define ").append(name).append(" lumen_vanilla").append(name).append('\n');
            undefines.append("#undef ").append(name).append('\n');
        }

        StringBuilder main = new StringBuilder("""
                void main() {
                    vec3 lumen_position; vec4 lumen_color; vec2 lumen_uv0; ivec2 lumen_overlay; ivec2 lumen_light; vec3 lumen_normal;
                    lumen_crowdInputs(lumen_position, lumen_color, lumen_uv0, lumen_overlay, lumen_light, lumen_normal);
                """);
        Map<String, String> values = Map.of("Position", "lumen_position", "Color", "lumen_color", "UV0", "lumen_uv0",
                "UV1", "lumen_overlay", "UV2", "lumen_light", "Normal", "lumen_normal");
        declared.forEach((name, type) -> main.append("    lumen_vanilla").append(name).append(" = ")
                .append(type).append('(').append(values.get(name)).append(");\n"));
        main.append("    lumen_pack_main();\n}\n");

        return afterVersion(globals.toString(), defines.toString()) + "\n" + undefines + inputs + "\n" + main;
    }

    public static String wrapFragment(String pack, String declarations, String prologue) {
        return afterVersion(pack, "#define main lumen_pack_main\n")
                + "\n#undef main\n" + declarations + "\nvoid main() {\n" + prologue + "\n    lumen_pack_main();\n}\n";
    }

    private static String afterVersion(String source, String insert) {
        Matcher version = VERSION.matcher(source);
        if (!version.find()) throw new IllegalArgumentException("Shader has no #version line");
        String line = version.group();
        return source.substring(0, version.end()) + (line.endsWith("\n") ? "" : "\n") + insert + source.substring(version.end());
    }
}
