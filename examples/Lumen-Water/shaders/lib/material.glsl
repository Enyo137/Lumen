uniform sampler2D LumenBlockAtlas;
in vec3 LumenTerrainPosition;
in vec2 LumenTerrainUV;
in vec4 LumenTerrainColor;
float materialAlpha(uint id) { return id==100u ? 0.35 : id==201u ? 0.4 : id==202u ? 0.6 : 0.3; }
vec3 materialNormal(vec3 baseNormal,uint id) {
    vec3 n=baseNormal;
    if((LumenMaterialFlags(LumenTerrainUV)&1u)!=0u)n=normalize(LumenTangentFrame(LumenTerrainPosition,LumenTerrainUV,n)*LumenDecodeNormalXYZ(LumenSampleNormal(LumenTerrainUV)));
#if OPTICS
    if(id==100u)n=normalize(n+vec3(sin(LumenTerrainPosition.x*1.7+elapsedSeconds)*0.12,0.0,cos(LumenTerrainPosition.z*1.3+elapsedSeconds)*0.12));
#endif
    return n;
}
