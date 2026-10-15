#version 450
#include "lib/uniforms.glsl"
// Unified attributes supplied by the live vanilla/Sodium vertex adapter.
in vec3 LumenTerrainPosition;
in vec2 LumenTerrainUV;
in vec4 LumenTerrainColor;
in vec2 LumenTerrainLight;
flat in uint LumenTerrainFlags;
uniform sampler2D LumenBlockAtlas;
uniform sampler2D LumenLightmap;
layout(location=0) out vec4 scene;
layout(location=1) out vec4 hdr;
layout(location=2) out vec4 normal;
layout(location=3) out vec4 albedo;
layout(location=4) out vec4 light;
layout(location=5) out float terrainDepth;
void main() {
    vec4 texel = texture(LumenBlockAtlas, LumenTerrainUV);
#ifdef ALPHA_CUTOUT
    if (texel.a * LumenTerrainColor.a < ALPHA_CUTOUT) discard;
#endif
    vec3 surface = texel.rgb * LumenTerrainColor.rgb;
    vec3 illumination = texture(LumenLightmap, LumenTerrainLight).rgb;
    vec3 dx = dFdx(LumenTerrainPosition), dy = dFdy(LumenTerrainPosition);
    vec3 n = normalize(cross(dx, dy));
    if (!gl_FrontFacing) n = -n;
    // Demonstration lighting intentionally exceeds 1; it is not Solas lighting.
    vec3 radiance = surface * illumination * (2.0 * EXPOSURE) * environment.w;
    scene = vec4(radiance / (1.0 + radiance), texel.a);
    hdr = vec4(radiance, 1.0);
    normal = vec4(n, 1.0);
    albedo = vec4(surface, 1.0);
    light = vec4(LumenTerrainLight, float(LumenTerrainFlags), 1.0);
    terrainDepth = gl_FragCoord.z;
}
