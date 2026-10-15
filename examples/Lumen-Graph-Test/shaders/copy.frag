#version 450
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 fragColor;
uniform sampler2D Source;
void main() { fragColor=textureLod(Source,LumenUV,0.0); }
