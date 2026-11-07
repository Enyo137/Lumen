#version 330
#extension GL_ARB_separate_shader_objects : require

// Vanilla core/entity.vsh, except that the per-vertex inputs a player's draw would compute on
// the CPU (posed position and normal, light, overlay, tint and skin UV) are derived here from a
// static part-local mesh and per-instance data. All outputs match entity.vsh.

#if defined(PER_FACE_LIGHTING) || !defined(NO_CARDINAL_LIGHTING)
#include <minecraft:light.glsl>
#endif
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;   // part-local position
layout(location = 1) in vec4 Color;      // unused (instance tint)
layout(location = 2) in vec2 UV0;        // skin UV in [0,1]
layout(location = 3) in ivec2 UV1;       // unused (instance overlay)
layout(location = 4) in ivec2 UV2;       // x = part index
layout(location = 5) in vec3 Normal;     // part-local face normal

// Per instance, ACTORBOT_STRIDE texels:
//   0: atlas origin (xy), scale (z), pose record index (w)
//   1: light uv (xy), overlay uv (zw)         2: tint RGBA
//   3 (trims only, ACTORBOT_SEPARATE_V_SCALE): V scale (x)
// Per pose record, ACTORBOT_POSE_STRIDE texels (shared by a body and the armour posed with it):
//   6s: slot s model rows 0..2, normal rows 0..2
//   normal row 0 .w = 1 when the normal matrix is trusted (no renormalisation, like PoseStack)
uniform samplerBuffer ActorbotInstances;
uniform samplerBuffer ActorbotPoses;

#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
uniform sampler2D Sampler1;
#endif

#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
uniform sampler2D Sampler2;
#endif

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;

#ifdef PER_FACE_LIGHTING
layout(location = 2) out vec4 vertexPerFaceColorBack;
layout(location = 3) out vec4 vertexPerFaceColorFront;
#else
layout(location = 2) out vec4 vertexColor;
#endif

#ifndef EMISSIVE
layout(location = 4) out vec4 lightMapColor;
#endif

#ifndef NO_OVERLAY
layout(location = 5) out vec4 overlayColor;
#endif

layout(location = 6) out vec2 texCoord0;
#ifdef GLINT
layout(location = 7) out vec2 texCoordGlint;
#endif

void main() {
    int base = gl_InstanceIndex * ACTORBOT_STRIDE;
    vec4 atlas = texelFetch(ActorbotInstances, base);
    vec4 lightOverlay = texelFetch(ActorbotInstances, base + 1);
    vec4 tint = texelFetch(ActorbotInstances, base + 2);
    int part = int(atlas.w) * ACTORBOT_POSE_STRIDE + UV2.x * 6;

    vec4 local = vec4(Position, 1.0);
    vec3 position = vec3(dot(texelFetch(ActorbotPoses, part), local),
                         dot(texelFetch(ActorbotPoses, part + 1), local),
                         dot(texelFetch(ActorbotPoses, part + 2), local));
    vec4 n0 = texelFetch(ActorbotPoses, part + 3);
    vec3 normal = vec3(dot(n0.xyz, Normal),
                       dot(texelFetch(ActorbotPoses, part + 4).xyz, Normal),
                       dot(texelFetch(ActorbotPoses, part + 5).xyz, Normal));
    if (n0.w < 0.5 && dot(normal, normal) > 0.0) normal = normalize(normal);
    // BufferBuilder stores normals as (int)(clamp(c, -1, 1) * 127) signed bytes.
    normal = trunc(clamp(normal, -1.0, 1.0) * 127.0) / 127.0;
    ivec2 light = ivec2(lightOverlay.xy);
    ivec2 overlay = ivec2(lightOverlay.zw);

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(position);
    cylindricalVertexDistance = fog_cylindrical_distance(position);

#ifdef PER_FACE_LIGHTING
    vec2 lightDir = minecraft_compute_light(Light0_Direction, Light1_Direction, normal);
    vertexPerFaceColorBack = minecraft_mix_light_separate(-lightDir, tint);
    vertexPerFaceColorFront = minecraft_mix_light_separate(lightDir, tint);
#elif defined(NO_CARDINAL_LIGHTING)
    vertexColor = tint;
#else
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, tint);
#endif

#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
    lightMapColor = sample_lightmap(Sampler2, light);
#endif

#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
    overlayColor = texelFetch(Sampler1, overlay, 0);
#endif

#ifdef ACTORBOT_SEPARATE_V_SCALE
    // An armour trim: its sprite UV mapping (origin, U scale in .z, V scale in texel 3 .x).
    texCoord0 = atlas.xy + UV0 * vec2(atlas.z, texelFetch(ActorbotInstances, base + 3).x);
#else
    texCoord0 = atlas.xy + UV0 * atlas.z;
#endif

#ifdef APPLY_TEXTURE_MATRIX
    texCoord0 = (TextureMat * vec4(texCoord0, 0.0, 1.0)).xy;
#endif

#ifdef GLINT
    texCoordGlint = (TextureMat * vec4(texCoord0, 0.0, 1.0)).xy;
#endif
}
