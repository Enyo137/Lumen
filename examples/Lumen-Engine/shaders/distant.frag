#version 450
in vec3 LumenGeometryViewPosition;
in vec3 LumenGeometryPosition;
in vec4 LumenGeometryColor;
in vec2 LumenGeometryUV;
layout(location=0) out vec4 scene;
layout(location=1) out vec4 distantData;
void main(){
    scene=LumenGeometryColor;
    ivec3 cell=LumenVoxelCoord(LumenGeometryPosition,textureSize(LumenVolume_lumen_blocks,0));
    distantData=vec4(LumenGeometryUV,length(LumenGeometryViewPosition),1+float(LumenBlockAttributes(cell)&32u)/32);
}
