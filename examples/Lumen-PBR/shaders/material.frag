#version 330 core
#ifdef LUMEN_GEOMETRY_STAGE
uniform sampler2D LumenGeometryTexture;
in vec3 LumenGeometryPosition;
in vec2 LumenGeometryUV;
in vec4 LumenGeometryColor;
#define MATERIAL_POSITION LumenGeometryPosition
#define MATERIAL_UV LumenGeometryUV
#define MATERIAL_COLOR LumenGeometryColor
#define MATERIAL_TEXTURE LumenGeometryTexture
#define MATERIAL_STAGE LUMEN_GEOMETRY_STAGE
#else
uniform sampler2D LumenBlockAtlas;
in vec3 LumenTerrainPosition;
in vec2 LumenTerrainUV;
in vec4 LumenTerrainColor;
#define MATERIAL_POSITION LumenTerrainPosition
#define MATERIAL_UV LumenTerrainUV
#define MATERIAL_COLOR LumenTerrainColor
#define MATERIAL_TEXTURE LumenBlockAtlas
#define MATERIAL_STAGE 0
#endif
layout(location=0) out vec4 scene;
layout(location=1) out vec4 data;
layout(location=2) out vec4 mappedNormal;
layout(location=3) out vec4 specular;
layout(location=4) out vec4 tangent;
layout(location=5) out vec4 basis;
void main() {
    vec3 n = LumenSurfaceNormal(MATERIAL_POSITION);
    mat3 tbn = LumenTangentFrame(MATERIAL_POSITION,MATERIAL_UV,n);
    vec4 tangentData = LumenTangentData(MATERIAL_POSITION,MATERIAL_UV,n);
    vec4 color = texture(MATERIAL_TEXTURE,MATERIAL_UV) * MATERIAL_COLOR;
    if(color.a < 0.1) discard;
    uint flags = LumenMaterialFlags(MATERIAL_UV);
    vec3 mapped = (flags & 1u) != 0u ? normalize(tbn * LumenDecodeNormalXYZ(LumenSampleNormal(MATERIAL_UV))) : n;
    vec4 spec = LumenSampleSpecular(MATERIAL_UV);
    float lighting = 0.25 + 0.75 * max(dot(mapped,normalize(vec3(0.4,0.9,0.2))),0.0);
    scene = vec4(color.rgb * lighting,color.a);
    data = vec4(float(LumenMaterialId(MATERIAL_UV)),float(flags),float(MATERIAL_STAGE),1.0);
    mappedNormal = vec4(mapped,1.0);
    specular = spec;
    tangent = tangentData;
    basis = vec4(dot(tbn[0],tbn[2]),length(tbn[0]),length(tbn[1]),determinant(tbn));
}
