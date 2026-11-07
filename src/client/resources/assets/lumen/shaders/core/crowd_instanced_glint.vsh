#version 330
#extension GL_ARB_separate_shader_objects : require

// Vanilla core/glint.vsh for the glint vanilla draws over trimmed armour, except that the vertex
// position is posed here from a static part-local armour mesh and the piece's pose record (the
// same record and the same arithmetic as crowd_instanced_player.vsh, so the glint lands exactly
// on its armour). The mesh keeps the entity vertex layout; only Position, UV0 and UV2 are read.
// Outputs match glint.vsh.

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;   // part-local position
layout(location = 2) in vec2 UV0;        // armour texture UV in [0,1]
layout(location = 4) in ivec2 UV2;       // x = part index

// Per instance, ACTORBOT_STRIDE texels; texel 0 .w is the pose record index.
uniform samplerBuffer ActorbotInstances;
uniform samplerBuffer ActorbotPoses;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec2 texCoord0;

void main() {
    int base = gl_InstanceIndex * ACTORBOT_STRIDE;
    vec4 atlas = texelFetch(ActorbotInstances, base);
    int part = int(atlas.w) * ACTORBOT_POSE_STRIDE + UV2.x * 6;

    vec4 local = vec4(Position, 1.0);
    vec3 position = vec3(dot(texelFetch(ActorbotPoses, part), local),
                         dot(texelFetch(ActorbotPoses, part + 1), local),
                         dot(texelFetch(ActorbotPoses, part + 2), local));

    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(position);
    cylindricalVertexDistance = fog_cylindrical_distance(position);
#ifdef ACTORBOT_SEPARATE_V_SCALE
    // Over a patterned shield the glint samples through the shield sprite's mapping (origin, U scale, V scale in texel 3).
    vec2 uv = atlas.xy + UV0 * vec2(atlas.z, texelFetch(ActorbotInstances, base + 3).x);
#else
    vec2 uv = UV0;
#endif
    texCoord0 = (TextureMat * vec4(uv, 0.0, 1.0)).xy;
}
