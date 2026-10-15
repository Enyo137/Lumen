#version 450
#include "lib/uniforms.glsl"
#include "lib/material.glsl"
layout(location=0) out vec4 scene;
layout(location=1) out vec4 accumulation;
layout(location=2) out vec4 revealage;
layout(location=3) out vec4 layers;
void main() {
    vec3 base=LumenSurfaceNormal(LumenTerrainPosition);
    uint id=LumenMaterialId(LumenTerrainUV);
    vec3 n=materialNormal(base,id);
    vec4 texel=texture(LumenBlockAtlas,LumenTerrainUV)*LumenTerrainColor;
    if(texel.a<0.01)discard;
    float alpha=id==0u||id==300u?clamp(texel.a,0.0,1.0):materialAlpha(id), thickness=0.0;
    vec3 color=id==100u ? vec3(0.0,0.3,1.0) : id==201u ? vec3(1,0,0) : id==202u ? vec3(0,0,1) : texel.rgb;
#if OPTICS
    vec2 uv=gl_FragCoord.xy/resolution;
    float opaqueDepth=texture(LumenOpaqueDepth,uv).r;
    vec3 viewPosition=mat3(viewRotation)*LumenTerrainPosition;
    thickness=opaqueDepth>0.0 ? clamp(length(LumenUnproject(uv,opaqueDepth,inverseProjection))-length(viewPosition),0.0,32.0) : 32.0;
    vec2 offset=(mat3(viewRotation)*n).xy*0.012*min(thickness,3.0);
    vec2 refractedUv=clamp(uv+offset,vec2(0.001),vec2(0.999));
    if(texture(LumenOpaqueDepth,refractedUv).r>gl_FragCoord.z)refractedUv=uv;
    vec3 behind=texture(LumenOpaqueColor,refractedUv).rgb;
    if(id==100u) {
        vec3 transmission=LumenBeerLambert(vec3(0.16,0.06,0.025),thickness);
        float fresnel=LumenWaterFresnel(abs(dot(n,normalize(-LumenTerrainPosition))),0.02);
        color=mix(behind*transmission+vec3(0.04,0.12,0.18)*(vec3(1.0)-transmission),skyColor.rgb,fresnel);
    } else if(id==201u||id==202u) color=mix(behind,behind*texel.rgb,0.65);
#endif
    scene=vec4(color,alpha);
    accumulation=LumenOitAccumulate(color,alpha,gl_FragCoord.z);
    revealage=vec4(alpha);
    layers=vec4(log(max(1.0-alpha,1e-6)),1.0,alpha,thickness);
}
