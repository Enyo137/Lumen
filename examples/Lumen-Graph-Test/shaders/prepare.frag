#version 450
#include "lib/uniforms.glsl"
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 hdrOutput;
layout(location=1) out vec4 auxiliaryOutput;
uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform sampler2D Lookup;
void main() {
    ivec2 pixel=clamp(ivec2(gl_FragCoord.xy),ivec2(0),ivec2(resolution)-1);
    hdrOutput=vec4(texelFetch(SceneColor,pixel,0).rgb*4.0,1.0);
    auxiliaryOutput=vec4(texelFetch(SceneDepth,pixel,0).r,
        texture(Lookup,LumenUV*32.0).r,inverseProjection[0][0],1.0);
}
