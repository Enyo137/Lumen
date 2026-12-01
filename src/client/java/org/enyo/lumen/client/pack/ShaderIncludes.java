package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.regex.Pattern;

final class ShaderIncludes {
    private static final Pattern INCLUDE = Pattern.compile("^\\s*#include\\s+[\"<]([^\">]+)[\">]\\s*(?://.*)?$");
    private final ShaderPackRepository.SourceReader reader;
    private final Map<String, String> definitions;
    private final ArrayDeque<String> stack = new ArrayDeque<>();
    ShaderIncludes(ShaderPackRepository.SourceReader reader, Map<String, String> definitions) { this.reader = reader; this.definitions = definitions; }

    String load(String path) throws IOException {
        String expanded = expand(path);
        StringBuilder defines = new StringBuilder("\n#define LUMEN_NATIVE 1\n");
        definitions.forEach((name, value) -> defines.append("#define ").append(name).append(' ').append(value).append('\n'));
        int version = expanded.indexOf("#version");
        if (version < 0) throw new IOException("Shader needs #version 450: " + path);
        int end = expanded.indexOf('\n', version);
        if (end < 0) end = expanded.length();
        return expanded.substring(0, end) + defines + "#line 2\n" + expanded.substring(Math.min(end + 1, expanded.length()));
    }

    private String expand(String path) throws IOException {
        if (stack.contains(path)) throw new IOException("Shader include cycle: " + stack + " -> " + path);
        if (stack.size() >= 32) throw new IOException("Shader includes exceed 32 levels.");
        stack.addLast(path);
        try {
            StringBuilder result = new StringBuilder();
            String[] lines = reader.text(path).split("\\R", -1);
            for (int index = 0; index < lines.length; index++) {
                var match = INCLUDE.matcher(lines[index]);
                if (match.matches()) {
                    String include = match.group(1);
                    if (include.contains("\\") || include.contains(":")) throw new IOException("Invalid include path: " + include);
                    String resolved;
                    if (include.startsWith("/")) resolved = Path.of(include.substring(1)).normalize().toString().replace('\\', '/');
                    else {
                        Path parent = Path.of(path).getParent();
                        resolved = (parent == null ? Path.of(include) : parent.resolve(include)).normalize().toString().replace('\\', '/');
                    }
                    ShaderPackRepository.validatePath(resolved);
                    result.append("\n// Lumen include: ").append(resolved).append("\n#line 1\n").append(expand(resolved));
                    result.append("\n#line ").append(index + 2).append('\n');
                } else {
                    if (stack.size() > 1 && lines[index].stripLeading().startsWith("#version")) throw new IOException("Included files must not declare #version: " + path);
                    result.append(lines[index]).append('\n');
                }
                if (result.length() > 4 * 1024 * 1024) throw new IOException("Expanded shader exceeds 4 MiB: " + path);
            }
            return result.toString();
        } finally { stack.removeLast(); }
    }
}
