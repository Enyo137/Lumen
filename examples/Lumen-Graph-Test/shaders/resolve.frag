#version 450
#include "lib/uniforms.glsl"
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 fragColor;
uniform sampler2D Hdr;
uniform sampler2D Bloom;
uniform sampler2D Aux;
uniform sampler2D Previous;
void main() {
    vec3 color=mix(textureLod(Hdr,LumenUV,0.0).rgb,textureLod(Bloom,LumenUV,1.0).rgb,0.5)*GAIN;
    vec4 auxiliary=texture(Aux,LumenUV);
    color.r=color.r*auxiliary.z+atmosphere.x*0.125+cameraDeltaAndHistory.x*0.125;
    color.b=auxiliary.y;
    #if HISTORY
    if (passInfo.z>0.5) color=mix(color,texture(Previous,LumenUV).rgb,0.25);
    #endif
    fragColor=vec4(color,1.0);
}
