#version 450
#include "lib/uniforms.glsl"
#include "lib/environment.glsl"
layout(location=0) in vec2 LumenUV;layout(location=0) out vec4 color;
uniform sampler2D Background;
uniform sampler2D SurfacePosition;
uniform sampler2D SurfaceNormal;
uniform sampler2D SurfaceData;
uniform sampler2D OpaqueDepth;
uniform sampler2D NextSurfaceDepth;
vec3 unproject(vec2 uv,float depth){vec4 p=inverseProjection*vec4(uv*2-1,depth,1);return p.xyz/p.w;}
void main() {
    vec4 data=texture(SurfaceData,LumenUV);vec4 position=texture(SurfacePosition,LumenUV);
    uint id=uint(data.r);vec3 background=texture(Background,LumenUV).rgb;
    if(position.w<0.5||!(id==100u||id==201u||id==202u)){color=vec4(background,1);return;}
    vec3 p=mat3(viewRotation)*position.xyz,n=normalize(mat3(viewRotation)*texture(SurfaceNormal,LumenUV).xyz);
    vec3 incident=normalize(p);if(dot(incident,n)>0)n=-n;
    float ior=id==100u?1.333:1.5;vec3 ray=refract(incident,n,environment.z==1?ior:1/ior);
    bool internal=dot(ray,ray)<0.00001;vec2 refracted=LumenUV;
    float opaque=max(texture(OpaqueDepth,LumenUV).r,texture(NextSurfaceDepth,LumenUV).r);
    float thickness=opaque>0?max(length(unproject(LumenUV,opaque))-length(p),0):32;
    if(!internal)for(int step=1;step<=16;step++) {
        float distance=min(thickness,32)*float(step*step)/256.0;vec3 samplePosition=p+ray*distance;
        vec4 clip=projection*vec4(samplePosition,1);if(clip.w<=0)break;vec2 uv=clip.xy/clip.w*0.5+0.5;
        if(any(lessThan(uv,vec2(0.001)))||any(greaterThan(uv,vec2(0.999))))break;
        float depth=max(texture(OpaqueDepth,uv).r,texture(NextSurfaceDepth,uv).r);if(depth>data.a+0.000001)continue;
        refracted=uv;
        if(depth>0&&samplePosition.z<=unproject(uv,depth).z)break;
    }
    background=texture(Background,refracted).rgb;
    float cosine=clamp(abs(dot(-incident,n)),0,1),f0=pow((ior-1)/(ior+1),2);
    float fresnel=internal?1:f0+(1-f0)*pow(1-cosine,5);
    vec3 transmission=id==100u?exp(-vec3(0.16,0.06,0.025)*min(thickness,32)):id==201u?vec3(1,0.45,0.45):vec3(0.4,0.4,1);
    vec3 scatter=id==100u?vec3(0.04,0.12,0.18)*(1-transmission):vec3(0);
    vec3 reflection=skyColor.rgb+lightningInfo.y*vec3(0.15);
    color=vec4(mix(background*transmission+scatter,reflection,fresnel),1);
}
