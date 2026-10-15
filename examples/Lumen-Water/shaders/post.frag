#version 450
#include "lib/uniforms.glsl"
#include "lib/environment.glsl"
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 color;
uniform sampler2D SceneColor;
uniform sampler2D Refraction;
uniform sampler2D HandDepth;
uniform sampler2D HandColor;
uniform sampler2D WorldColor;
uniform sampler2D Accumulation;
uniform sampler2D Revealage;
uniform sampler2D Layers;
uniform sampler2D SurfaceData;
uniform sampler2D SurfaceNormal;
uniform sampler2D SurfaceDepth;
uniform sampler2D OpaqueDepth;
uniform sampler2D OpaqueColor;
void main() {
    // First-person depth has a separate projection: any surviving hand pixel wins.
    bool handChanged=any(notEqual(texture(HandColor,LumenUV),texture(WorldColor,LumenUV)));
    if(texture(HandDepth,LumenUV).r>0.0||handChanged) {
        color=texture(SceneColor,LumenUV);
        return;
    }
    vec4 accumulated=texture(Accumulation,LumenUV);
    float transmission=clamp(texture(Revealage,LumenUV).r,0.0,1.0);
#if VIEW==1
    color=vec4(texture(Layers,LumenUV).y/8.0,transmission,0.0,1.0);
#elif VIEW==2
    uint id=uint(texture(SurfaceData,LumenUV).r);
    color=vec4(id==100u?vec3(0,1,1):id==201u?vec3(1,0,0):id==202u?vec3(0,0,1):vec3(0),1);
#elif VIEW==3
    color=vec4(texture(SurfaceNormal,LumenUV).xyz*0.5+0.5,1);
#elif VIEW==4
    color=vec4(texture(SurfaceDepth,LumenUV).r*16.0,texture(OpaqueDepth,LumenUV).r*16.0,0,1);
#else
    vec3 transparent=accumulated.rgb/max(accumulated.a,1e-5);
    vec3 composed=mix(transparent,texture(SceneColor,LumenUV).rgb,transmission);
#if OPTICS
    uint surfaceId=uint(texture(SurfaceData,LumenUV).r);
    if(surfaceId==100u||surfaceId==201u||surfaceId==202u)composed=texture(Refraction,LumenUV).rgb;
    if(environment.z==1.0) {
        float z=texture(OpaqueDepth,LumenUV).r;
        vec4 p=inverseProjection*vec4(LumenUV*2.0-1.0,z,1.0);
        float distance=z>0.0?min(length(p.xyz/max(abs(p.w),1e-6)),32.0):32.0;
        vec3 attenuation=exp(-vec3(0.16,0.06,0.025)*distance);
        float vision=max(potionInfo.y,visionEffects.z);
        vec3 scattering=vec3(0.04,0.12,0.18)*(0.5+eyeBrightness.w*0.5);
        composed=composed*mix(attenuation,vec3(1),clamp(vision*0.5,0,1))+scattering*(vec3(1)-attenuation);
    }
#endif
    color=vec4(composed,1.0);
#endif
}
