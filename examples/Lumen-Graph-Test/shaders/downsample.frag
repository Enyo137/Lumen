#version 450
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 fragColor;
uniform sampler2D Hdr;
void main() { fragColor=textureLod(Hdr,LumenUV,2.0); }
