#version 450
uniform sampler2D LumenBlockAtlas;
in vec3 LumenTerrainPosition;
in vec2 LumenTerrainUV;
in vec4 LumenTerrainColor;
layout(location=0) out vec4 scene;
layout(location=1) out vec4 position;
void main() {
    vec3 normal=LumenSurfaceNormal(LumenTerrainPosition);
    vec4 color=texture(LumenBlockAtlas,LumenTerrainUV)*LumenTerrainColor;
    if(color.a<0.1)discard;
    scene=color;position=vec4(LumenTerrainPosition,1.0);
#if !SYNTHETIC
    ivec3 p=LumenVoxelCoord(LumenTerrainPosition-normal*0.02,imageSize(LumenImage_voxel));
    if(LumenVoxelInside(p,imageSize(LumenImage_voxel)))imageStore(LumenImage_voxel,p,uvec4(LumenMaterialId(LumenTerrainUV)==115u ? 2u : 1u));
#endif
}
