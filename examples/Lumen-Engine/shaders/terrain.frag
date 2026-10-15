#version 450
in vec3 LumenTerrainPosition;in vec2 LumenTerrainUV;in vec4 LumenTerrainColor;
uniform sampler2D LumenBlockAtlas;
layout(location=0) out vec4 scene;layout(location=1) out vec4 stateData;
void main(){scene=texture(LumenBlockAtlas,LumenTerrainUV)*LumenTerrainColor;if(scene.a<0.1)discard;vec3 n=LumenSurfaceNormal(LumenTerrainPosition);ivec3 p=LumenBlockCoord(LumenTerrainPosition,n);vec4 tangent;vec3 bakedNormal;bool baked=LumenBakedTangent(p,LumenTerrainPosition,LumenTerrainUV,tangent,bakedNormal);stateData=vec4(float(LumenBlockMaterial(p)),float(LumenBlockState(p)),baked?1:0,float((LumenBlockAttributes(p)>>8u)&15u));}
