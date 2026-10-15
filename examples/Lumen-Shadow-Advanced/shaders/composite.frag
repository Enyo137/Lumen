#version 450
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 transmission;
layout(location=1) out vec4 proof;
uniform sampler2D ShadowDepth;
uniform sampler2D ShadowOpaqueDepth;
uniform sampler2D ShadowColor0;
uniform sampler2DShadow ShadowDepthCompare;
uniform sampler2DShadow ShadowLinearCompare;
void main() {
    float z=texture(ShadowDepth,LumenUV).r;
    transmission=texture(ShadowColor0,LumenUV);
    // Comparing just in front and behind tests the comparison sampler independently.
    proof=vec4(texture(ShadowDepthCompare,vec3(LumenUV,z-0.0001)),texture(ShadowDepthCompare,vec3(LumenUV,z+0.0001)),textureLod(ShadowDepth,LumenUV,1).r,textureLod(ShadowColor0,LumenUV,1).r);
    transmission.a=texture(ShadowLinearCompare,vec3(LumenUV,z-0.0001));
}
