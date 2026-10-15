package org.enyo.lumen.client.render;
/** Minecraft grayscale glyphs store coverage in red rather than alpha. */
final class LegacyFontShader {
    static String decorate(String source){
        if(!java.util.regex.Pattern.compile("\\btexture\\s*\\(\\s*Sampler0\\s*,").matcher(source).find())return source;
        source=source.replaceAll("\\btexture\\s*\\(\\s*Sampler0\\s*,","lumen_fontTexture(");
        int version=source.indexOf('\n');
        source=source.substring(0,version+1)+"vec4 lumen_fontTexture(vec2 uv);vec4 lumen_fontTexture(vec2 uv,float bias);\n"+source.substring(version+1);
        String coverage="\n#ifdef IS_GRAYSCALE\nreturn sampleColor.rrrr;\n#else\nreturn sampleColor;\n#endif\n}\n";
        return source+"\nvec4 lumen_fontTexture(vec2 uv){vec4 sampleColor=texture(Sampler0,uv);"+coverage+
            "\nvec4 lumen_fontTexture(vec2 uv,float bias){vec4 sampleColor=texture(Sampler0,uv,bias);"+coverage;
    }
}
