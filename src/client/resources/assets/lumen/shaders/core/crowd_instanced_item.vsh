#version 330
#extension GL_ARB_separate_shader_objects : require

// Vanilla core/item.vsh, except that what VertexConsumer.putBakedQuad computes on the CPU per
// vertex (posed position and normal, light, overlay, tint colour) is derived here from a static
// item-space mesh and per-instance data. All outputs match item.vsh.

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;   // item-space quad position
layout(location = 1) in vec4 Color;      // unused (instance tint)
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;       // x = tint layer + 1, 0 = untinted
layout(location = 4) in ivec2 UV2;       // unused (instance light)
layout(location = 6) in vec3 Normal;     // the quad direction's unit vector

// Per instance, ACTORBOT_STRIDE texels:
//   0..2 model rows   3..5 normal rows (row 3 .w = 1 when trusted, i.e. no renormalisation)
//   6 light uv (xy), overlay uv (zw)   7 + k tint colour of layer k
uniform samplerBuffer ActorbotInstances;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec4 lightMapColor;
layout(location = 4) out vec4 overlayColor;

layout(location = 5) out vec2 texCoord0;
#ifdef GLINT
layout(location = 6) out vec2 texCoordGlint;
#endif

void main() {
    int base = gl_InstanceIndex * ACTORBOT_STRIDE;

    vec4 local = vec4(Position, 1.0);
    vec3 position = vec3(dot(texelFetch(ActorbotInstances, base), local),
                         dot(texelFetch(ActorbotInstances, base + 1), local),
                         dot(texelFetch(ActorbotInstances, base + 2), local));
    vec4 n0 = texelFetch(ActorbotInstances, base + 3);
    vec3 normal = vec3(dot(n0.xyz, Normal),
                       dot(texelFetch(ActorbotInstances, base + 4).xyz, Normal),
                       dot(texelFetch(ActorbotInstances, base + 5).xyz, Normal));
    if (n0.w < 0.5 && dot(normal, normal) > 0.0) normal = normalize(normal);
    // BufferBuilder stores normals as (int)(clamp(c, -1, 1) * 127) signed bytes.
    normal = trunc(clamp(normal, -1.0, 1.0) * 127.0) / 127.0;

    vec4 lightOverlay = texelFetch(ActorbotInstances, base + 6);
    vec4 color = UV1.x == 0 ? vec4(1.0) : texelFetch(ActorbotInstances, base + 6 + UV1.x);

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(position);
    cylindricalVertexDistance = fog_cylindrical_distance(position);
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, color);
    lightMapColor = sample_lightmap(Sampler2, ivec2(lightOverlay.xy));
    overlayColor = texelFetch(Sampler1, ivec2(lightOverlay.zw), 0);

    texCoord0 = UV0;
#ifdef GLINT
    texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
#endif
}
