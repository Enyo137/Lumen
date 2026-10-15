#version 450
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 color;
uniform sampler2D SceneColor;
uniform sampler2D Hdr;
uniform sampler2D Normals;
uniform sampler2D Albedo;
uniform sampler2D Light;
uniform sampler2D WorldDepth;
uniform sampler2D HandDepth;
uniform sampler2D TerrainDepth;
void main() {
    vec4 scene = texture(SceneColor, LumenUV);
    vec4 hdr = texture(Hdr, LumenUV);
    bool hand = texture(HandDepth, LumenUV).r > 0.0;
    float worldDepth = texture(WorldDepth, LumenUV).r;
    float terrainDepth = texture(TerrainDepth, LumenUV).r;
    bool occluded = abs(worldDepth - terrainDepth) > max(1e-7, abs(terrainDepth) * 1e-5);
    if (hdr.a == 0.0 || hand || worldDepth == 0.0 || occluded) { color = scene; return; }
#if VIEW == 1
    color = vec4(texture(Normals, LumenUV).xyz * 0.5 + 0.5, 1.0);
#elif VIEW == 2
    color = vec4(texture(Albedo, LumenUV).rgb, 1.0);
#elif VIEW == 3
    color = vec4(texture(Light, LumenUV).xy, 0.0, 1.0);
#elif VIEW == 4
    color = vec4(hdr.rgb * 0.25, 1.0);
#else
    color = scene;
#endif
}
