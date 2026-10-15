package org.enyo.lumen.client.render;

/** Raw linear PBR maps plus a UV-derived, orthonormal tangent frame. */
public final class PbrShader {
    private PbrShader() { }
    public static String decorate(String source, boolean materials) {
        return decorate(source,materials,false);
    }
    public static String decorate(String source,org.enyo.lumen.client.pack.NativeShaderPack.Materials materials) {
        return decorate(source,materials!=null,materials!=null&&materials.textureFormat().equals("labpbr"));
    }
    private static String decorate(String source,boolean materials,boolean labSpecular) {
        var version = java.util.regex.Pattern.compile("(?m)^\\h*#version\\h+\\d+[^\\r\\n]*").matcher(source);
        if (!version.find()) throw new IllegalArgumentException("PBR fragments need a version line.");
        int end = version.end();
        String samplers = materials ? """
                uniform sampler2D LumenMaterialTexture;
                uniform sampler2D LumenNormalTexture;
                uniform sampler2D LumenSpecularTexture;
                uvec4 lumen_material_bytes(vec2 uv) {
                    ivec2 size = textureSize(LumenMaterialTexture, 0);
                    ivec2 pixel = clamp(ivec2(floor(uv * vec2(size))), ivec2(0), size - 1);
                    return uvec4(round(texelFetch(LumenMaterialTexture, pixel, 0) * 255.0));
                }
                uint LumenMaterialId(vec2 uv) {
                    uvec3 b = lumen_material_bytes(uv).rgb;
                    return b.r | (b.g << 8u) | (b.b << 16u);
                }
                uint LumenMaterialFlags(vec2 uv) { return lumen_material_bytes(uv).a; }
                vec4 LumenSampleNormal(vec2 uv) { return texture(LumenNormalTexture, uv); }
                vec4 LumenSampleSpecular(vec2 uv) {
                #if LUMEN_PBR_LAB_SPECULAR
                    return textureLod(LumenSpecularTexture,uv,floor(max(textureQueryLod(LumenSpecularTexture,uv).x,0.0)+0.5));
                #else
                    return texture(LumenSpecularTexture, uv);
                #endif
                }
                """ : """
                uint LumenMaterialId(vec2 uv) { return 0u; }
                uint LumenMaterialFlags(vec2 uv) { return 0u; }
                vec4 LumenSampleNormal(vec2 uv) { return vec4(0.5,0.5,1.0,1.0); }
                vec4 LumenSampleSpecular(vec2 uv) { return vec4(0.0); }
                """;
        return source.substring(0,end) + "\n#define LUMEN_PBR_ENABLED " + (materials ? 1 : 0) + "\n#define LUMEN_PBR_LAB_SPECULAR "+(labSpecular?1:0)+"\n" + samplers + TANGENTS + source.substring(end);
    }
    public static final String TANGENTS = """
            vec3 lumen_safe_normalize(vec3 v, vec3 fallback) {
                float lengthSq = dot(v,v);
                return lengthSq > 1e-20 ? v * inversesqrt(lengthSq) : fallback;
            }
            vec3 LumenSurfaceNormal(vec3 position) {
                vec3 n = lumen_safe_normalize(cross(dFdx(position), dFdy(position)), vec3(0.0,0.0,1.0));
                return gl_FrontFacing ? n : -n;
            }
            vec4 LumenTangentData(vec3 position, vec2 uv, vec3 normal) {
                vec3 n = lumen_safe_normalize(normal, LumenSurfaceNormal(position));
                vec3 px = dFdx(position), py = dFdy(position);
                vec2 ux = dFdx(uv), uy = dFdy(uv);
                float determinant = ux.x * uy.y - ux.y * uy.x;
                vec3 axis = abs(n.z) < 0.999 ? vec3(0.0,0.0,1.0) : vec3(0.0,1.0,0.0);
                vec3 fallback = normalize(cross(axis,n));
                if (abs(determinant) < 1e-12) return vec4(fallback,1.0);
                vec3 t = (px * uy.y - py * ux.y) / determinant;
                vec3 b = (py * ux.x - px * uy.x) / determinant;
                t = lumen_safe_normalize(t - n * dot(n,t), fallback);
                float handedness = dot(cross(n,t), b) < 0.0 ? -1.0 : 1.0;
                return vec4(t,handedness);
            }
            mat3 LumenTangentFrame(vec3 position, vec2 uv, vec3 normal) {
                vec3 n = lumen_safe_normalize(normal, LumenSurfaceNormal(position));
                vec4 t = LumenTangentData(position,uv,n);
                return mat3(t.xyz, cross(n,t.xyz) * t.w, n);
            }
            vec3 LumenDecodeNormalXYZ(vec4 texel) {
                return lumen_safe_normalize(texel.xyz * 2.0 - 1.0, vec3(0.0,0.0,1.0));
            }
            vec3 LumenDecodeNormalXY(vec4 texel) {
                vec2 xy = texel.xy * 2.0 - 1.0;
                return lumen_safe_normalize(vec3(xy,sqrt(max(0.0,1.0-dot(xy,xy)))),vec3(0.0,0.0,1.0));
            }
            """;
}
