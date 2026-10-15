#version 450
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 color;
void main() { color=texelFetch(LumenVolume_lightA,ivec3(ivec2(gl_FragCoord.xy).x,8,ivec2(gl_FragCoord.xy).y),0); }
