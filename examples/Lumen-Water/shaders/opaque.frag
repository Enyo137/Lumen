#version 450
in vec3 LumenTerrainPosition;
in vec2 LumenTerrainUV;
in vec4 LumenTerrainColor;
in vec2 LumenTerrainLight;
uniform sampler2D LumenBlockAtlas;
uniform sampler2D LumenLightmap;
layout(location=0) out vec4 scene;
layout(location=1) out vec4 normal;
layout(location=2) out vec4 material;
void main() {
    vec3 n=LumenSurfaceNormal(LumenTerrainPosition);
    vec4 texel=texture(LumenBlockAtlas,LumenTerrainUV)*LumenTerrainColor;
    if(texel.a<0.1)discard;
    scene=vec4(texel.rgb*texture(LumenLightmap,LumenTerrainLight).rgb,texel.a);
    normal=vec4(n,1.0);material=vec4(float(LumenMaterialId(LumenTerrainUV)),gl_FragCoord.z,0.0,1.0);
}
