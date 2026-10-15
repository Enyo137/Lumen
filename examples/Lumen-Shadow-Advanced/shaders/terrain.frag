#version 450
uniform sampler2D LumenBlockAtlas;
in vec2 LumenTerrainUV;
in vec4 LumenTerrainColor;
in vec3 LumenShadowPosition;
layout(location=0) out vec4 transmission;
layout(location=1) out vec4 metadata;
void main() {
    vec4 texel=texture(LumenBlockAtlas,LumenTerrainUV)*LumenTerrainColor;
    if(texel.a<0.1)discard;
#if LUMEN_SHADOW_TRANSLUCENT
    transmission=vec4(mix(vec3(1),texel.rgb,texel.a),texel.a);
#else
    transmission=vec4(0,0,0,1);
#endif
    metadata=vec4(1,float(LumenMaterialId(LumenTerrainUV)),LumenShadowPosition.y,1);
    imageAtomicAdd(LumenImage_casters,ivec2(0),1u);
}
