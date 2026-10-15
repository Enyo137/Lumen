#version 450
#include "lib/uniforms.glsl"
uniform sampler2D LumenMaterialTexture;
vec3 LumenTerrainVertex(vec3 p) {
    uvec3 bytes=uvec3(round(textureLod(LumenMaterialTexture,LumenTerrainUV,0).rgb*255.0));
    uint id=bytes.r|(bytes.g<<8u)|(bytes.b<<16u);
    if(id==100u) {
        // Both wavelengths divide 40. Reduce the high origin before adding the
        // local position so large world coordinates cannot erase vertex fractions.
        vec2 absolute=mod(p.xz+cameraPositionLow.xz+mod(cameraPositionHigh.xz,vec2(40.0)),vec2(40.0));
        float distanceFade=1.0-smoothstep(32.0,96.0,length(p.xz));
        p.y+=WAVE_AMPLITUDE*distanceFade*(sin(absolute.x*0.7853981634+elapsedSeconds*1.1)+cos(absolute.y*0.6283185307+elapsedSeconds*0.9));
    }
    return p;
}
