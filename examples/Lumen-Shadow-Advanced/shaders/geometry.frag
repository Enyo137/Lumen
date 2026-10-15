#version 450
uniform sampler2D LumenGeometryTexture;
in vec2 LumenGeometryUV;
in vec4 LumenGeometryColor;
in vec3 LumenShadowPosition;
layout(location=0) out vec4 transmission;
layout(location=1) out vec4 metadata;
void main() {
    vec4 texel=texture(LumenGeometryTexture,LumenGeometryUV)*LumenGeometryColor;
    if(texel.a<0.1)discard;
    transmission=vec4(0,0,0,1);
    metadata=vec4(float(LUMEN_GEOMETRY_STAGE+1),0,LumenShadowPosition.y,1);
    imageAtomicAdd(LumenImage_casters,ivec2(0),1u);
}
