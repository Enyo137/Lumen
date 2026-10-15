#ifndef LUMEN_UNIFORMS_INCLUDED
#define LUMEN_UNIFORMS_INCLUDED
layout(std140) uniform LumenFrame { vec2 resolution; float elapsedSeconds; float reserved; };
layout(std140) uniform LumenPass { vec4 outputInfo; vec4 passInfo; };
layout(std140) uniform LumenCamera {
    mat4 projection; mat4 inverseProjection;
    mat4 viewRotation; mat4 inverseViewRotation;
    mat4 previousProjection; mat4 previousViewRotation;
    vec4 cameraPosition; vec4 previousCameraPosition;
    vec4 cameraPositionHigh; vec4 cameraPositionLow;
    vec4 cameraDeltaAndHistory; vec4 jitterAndPrevious;
};
layout(std140) uniform LumenWorld {
    vec4 clocks; vec4 atmosphere; vec4 skyAngles; vec4 skyColor;
    vec4 fogColor; vec4 fogDistances; vec4 sunDirection; vec4 environment;
};
#endif
