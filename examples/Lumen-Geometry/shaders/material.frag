#version 330 core
uniform sampler2D LumenGeometryTexture;
#if !defined(EMISSIVE) && !defined(IS_SEE_THROUGH) && !defined(NO_LIGHTMAP) && !defined(IS_GUI)
uniform sampler2D Sampler2;
#endif
in vec2 LumenGeometryUV;
in vec4 LumenGeometryColor;
in vec2 LumenGeometryLight;
in vec4 LumenGeometryOverlay;
in vec3 LumenGeometryViewPosition;
layout(location = 0) out vec4 scene;
layout(location = 1) out vec4 data;
layout(location = 2) out vec4 normal;
layout(location = 3) out vec4 albedo;
layout(location = 4) out float depth;
void main() {
    vec4 color = texture(LumenGeometryTexture, LumenGeometryUV) * LumenGeometryColor;
#ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) discard;
#else
    if (color.a < 0.1) discard;
#endif
    vec3 n = normalize(cross(dFdx(LumenGeometryViewPosition), dFdy(LumenGeometryViewPosition)));
    if (!gl_FrontFacing) n = -n;
    vec3 light = vec3(1.0);
#if !defined(EMISSIVE) && !defined(IS_SEE_THROUGH) && !defined(NO_LIGHTMAP) && !defined(IS_GUI)
    light = texture(Sampler2, LumenGeometryLight).rgb;
#endif
    vec3 surface = mix(LumenGeometryOverlay.rgb, color.rgb, LumenGeometryOverlay.a);
    scene = vec4(surface * light, color.a);
    data = vec4(float(LUMEN_GEOMETRY_STAGE), LumenGeometryLight, 1.0);
    normal = vec4(n, 1.0);
    albedo = color;
    depth = gl_FragCoord.z;
}
