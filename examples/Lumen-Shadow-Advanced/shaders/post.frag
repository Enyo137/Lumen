#version 450
#include "lib/uniforms.glsl"
layout(std140) uniform LumenShadow {mat4 shadowViewProjection;mat4 inverseShadowViewProjection;vec4 shadowMapInfo;vec4 shadowLight;vec4 shadowBias;};
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 color;
uniform sampler2D SceneColor;
uniform sampler2D WorldDepth;
uniform sampler2D HandDepth;
uniform sampler2D ShadowDepth;
uniform sampler2D ShadowOpaqueDepth;
uniform sampler2D ShadowColor;
void main() {
    vec4 scene=texture(SceneColor,LumenUV);vec3 light=vec3(1);
    float z=texture(WorldDepth,LumenUV).r;
    if(z>0&&texture(HandDepth,LumenUV).r==0&&shadowMapInfo.w>0) {
        vec4 p=inverseProjection*vec4(LumenUV*2-1,z,1);p/=p.w;
        vec4 s=shadowViewProjection*inverseViewRotation*vec4(p.xyz,1);s/=s.w;vec2 uv=s.xy*0.5+0.5;
        if(all(greaterThanEqual(uv,vec2(0)))&&all(lessThanEqual(uv,vec2(1)))&&s.z>=0&&s.z<=1) {
            if(s.z-shadowBias.x>texture(ShadowOpaqueDepth,uv).r)light=vec3(0);
            else if(s.z-shadowBias.x>texture(ShadowDepth,uv).r)light=texture(ShadowColor,uv).rgb;
        }
    }
    color=vec4(scene.rgb*(vec3(0.35)+0.65*light),scene.a);
}
