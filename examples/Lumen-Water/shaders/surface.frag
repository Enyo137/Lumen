#version 450
#include "lib/uniforms.glsl"
#include "lib/material.glsl"
layout(location=0) out vec4 scene;
layout(location=1) out vec4 position;
layout(location=2) out vec4 normal;
layout(location=3) out vec4 data;
void main() {
    vec3 base=LumenSurfaceNormal(LumenTerrainPosition);
    uint id=LumenMaterialId(LumenTerrainUV);
    vec3 n=materialNormal(base,id);
    vec4 texel=texture(LumenBlockAtlas,LumenTerrainUV)*LumenTerrainColor;
    if(texel.a<0.01)discard;
    scene=vec4(0.0);position=vec4(LumenTerrainPosition,environment.z==1.0?2.0:1.0);normal=vec4(n,1.0);
    data=vec4(float(id),id==0u||id==300u?clamp(texel.a,0.0,1.0):materialAlpha(id),texture(LumenOpaqueDepth,gl_FragCoord.xy/resolution).r,gl_FragCoord.z);
}
