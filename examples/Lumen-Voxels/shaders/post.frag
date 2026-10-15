#version 450
uniform sampler2D SceneColor;
uniform sampler2D Positions;
uniform sampler2D Slice;
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 color;
void main() {
#if SYNTHETIC
    vec3 light=texture(Slice,LumenUV).rgb;
    color=vec4(light/(light+vec3(1.0)),1.0);
#else
    vec4 surface=texture(Positions,LumenUV);
    vec3 lighting=vec3(0.0);
    ivec3 p=LumenVoxelCoord(surface.xyz,imageSize(LumenImage_voxel));
    if(surface.w>0.5&&LumenVoxelInside(p,imageSize(LumenImage_voxel)))lighting=texelFetch(LumenVolume_lightA,p,0).rgb;
    vec4 scene=texture(SceneColor,LumenUV);
    color=vec4(scene.rgb*(vec3(0.15)+lighting/(lighting+vec3(1.0))),scene.a);
#endif
}
