#version 330

// Minecraft 26.2 compiles GLSL natively on OpenGL (gl_InstanceID) and through glslang with Vulkan
// semantics on Vulkan (gl_InstanceIndex). Instances are drawn with first instance 0, so both agree.
#ifdef VULKAN
#define LUMEN_INSTANCE gl_InstanceIndex
#else
#define LUMEN_INSTANCE gl_InstanceID
#endif

// Glint and decal layers redraw their piece with depth EQUAL from a different shader: both must
// compute exactly the same position (Vulkan's compiler may otherwise contract the math differently).
invariant gl_Position;

// Vanilla core/item.vsh, except that what VertexConsumer.putBakedQuad computes on the CPU per
// vertex (posed position and normal, light, overlay, tint colour) is derived here from a static
// item-space mesh and per-instance data. All outputs match item.vsh.

#ifndef LUMEN_GLINT_PASS
#moj_import <minecraft:light.glsl>
#endif
#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#ifndef LUMEN_GLINT_PASS
#moj_import <minecraft:sample_lightmap.glsl>
#endif

in vec3 Position;   // item-space quad position
in vec4 Color;      // unused (instance tint)
in vec2 UV0;
in ivec2 UV1;       // x = tint layer + 1, 0 = untinted
in ivec2 UV2;       // unused (instance light)
in vec3 Normal;     // the quad direction's unit vector

// Per instance, ACTORBOT_STRIDE texels:
//   0..2 model rows   3..5 normal rows (row 3 .w = 1 when trusted, i.e. no renormalisation)
//   6 light uv (xy), overlay uv (zw)   7 + k tint colour of layer k
uniform samplerBuffer ActorbotInstances;

#ifndef LUMEN_GLINT_PASS
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
#endif

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
#ifndef LUMEN_GLINT_PASS
out vec4 vertexColor;
out vec4 lightMapColor;
out vec4 overlayColor;
#endif

out vec2 texCoord0;
#ifdef GLINT
out vec2 texCoordGlint;
#endif

void main() {
    int base = LUMEN_INSTANCE * ACTORBOT_STRIDE;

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
#ifdef LUMEN_GLINT_PASS
    // Vanilla glint.vsh: the foil pass reuses the item's vertices with the glint texture matrix.
    texCoord0 = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
#else
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, color);
    lightMapColor = sample_lightmap(Sampler2, ivec2(lightOverlay.xy));
    overlayColor = texelFetch(Sampler1, ivec2(lightOverlay.zw), 0);

    texCoord0 = UV0;
#endif
#ifdef GLINT
    texCoordGlint = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
#endif
}
