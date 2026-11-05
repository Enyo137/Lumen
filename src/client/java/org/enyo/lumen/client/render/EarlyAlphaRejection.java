package org.enyo.lumen.client.render;

import java.util.Set;
import java.util.regex.Pattern;

/** A proof by a narrow grammar, not a heuristic search for an albedo sample. */
public final class EarlyAlphaRejection {
    private EarlyAlphaRejection() {}
    private static final Pattern BODY=Pattern.compile("void\\s+lumen_original_main\\s*\\(\\s*\\)\\s*\\{\\s*(?:lumen_legacyOutput0\\s*=\\s*vec4\\s*\\(\\s*0\\s*,\\s*0\\s*,\\s*0\\s*,\\s*1\\s*\\)\\s*;\\s*)?vec4\\s+(\\w+)\\s*=\\s*texture\\s*\\(\\s*(\\w+)\\s*,\\s*(\\w+(?:\\.xy)?)\\s*\\)\\s*;\\s*lumen_legacyOutput0\\s*=\\s*vec4\\s*\\(([^;{}]+),\\s*\\1\\.a\\s*\\)\\s*;\\s*}");
    private static final Set<String> PURE=Set.of("vec2","vec3","vec4","float","normalize","dot","cross","length","max","min","clamp","mix","pow","exp","exp2","log","log2","sqrt","abs","sin","cos","smoothstep","step");
    public static String apply(String source,String operator,float threshold) {
        if(!Set.of(">",">=","<","<=","==","!=").contains(operator)||!Float.isFinite(threshold))return source;
        // Unexpanded macros/includes can hide alpha writes, derivatives or side effects.
        if(Pattern.compile("(?m)^\\h*#\\h*(?!(?:version|extension|line)\\b)\\w+").matcher(source).find())return source;
        var body=BODY.matcher(source);
        if(!body.find())return source;
        String rgb=body.group(4);
        // Reject assignments, increments, helper calls, derivatives, extra samples and side effects.
        if(!rgb.matches("[\\w.\\s,+*/()\\-]+")||rgb.contains("++")||rgb.contains("--"))return source;
        var calls=Pattern.compile("\\b(\\w+)\\s*\\(").matcher(rgb);
        while(calls.find())if(!PURE.contains(calls.group(1)))return source;
        // Extra functions can contain side effects even if the matching main is simple.
        var functions=Pattern.compile("\\b\\w+\\s+(\\w+)\\s*\\([^;{}]*\\)\\s*\\{").matcher(source);
        while(functions.find())if(!Set.of("main","lumen_original_main","lumen_legacyProjection","lumen_originalFluidUV","lumen_originalWaterUV").contains(functions.group(1)))return source;
        int sampleEnd=source.indexOf(';',body.end(3))+1;
        return source.substring(0,sampleEnd)+"if(!("+body.group(1)+".a"+operator+threshold+"))discard;"+source.substring(sampleEnd);
    }
}
