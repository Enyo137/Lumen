package org.enyo.lumen.client.crowd;

import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * For a resource pack's own entity, item or glint vertex shader (see PackShaderWrapper.wrapVertex):
 * the per-vertex values vanilla's vertex buffer would hold for an instanced player, derived from
 * Lumen's static meshes and instance data. Each is the input half of the matching
 * {@code lumen:core/crowd_instanced_*.vsh}, which is pixel-tested against vanilla; keep them in step.
 */
final class CrowdShaderInputs {
    private CrowdShaderInputs() {}

    /** The inputs for a Lumen crowd vertex shader, or null if it has none. */
    static @Nullable String forShader(Identifier lumenShader) {
        return switch (lumenShader.getPath()) {
            case "core/crowd_instanced_item" -> ITEM;
            case "core/crowd_instanced_player" -> PLAYER;
            case "core/crowd_instanced_glint" -> GLINT;
            default -> null;
        };
    }

    private static final String SIGNATURE =
            "void lumen_crowdInputs(out vec3 position, out vec4 color, out vec2 uv0, out ivec2 overlay, out ivec2 light, out vec3 normal)";

    /** crowd_instanced_item.vsh. */
    private static final String ITEM = """
            layout(location = 0) in vec3 Position;   // item-space quad position
            layout(location = 2) in vec2 UV0;
            layout(location = 3) in ivec2 UV1;       // x = tint layer + 1, 0 = untinted
            layout(location = 6) in vec3 Normal;     // the quad direction's unit vector
            uniform samplerBuffer ActorbotInstances;
            """ + SIGNATURE + """
             {
                int base = gl_InstanceIndex * ACTORBOT_STRIDE;
                vec4 local = vec4(Position, 1.0);
                position = vec3(dot(texelFetch(ActorbotInstances, base), local),
                                dot(texelFetch(ActorbotInstances, base + 1), local),
                                dot(texelFetch(ActorbotInstances, base + 2), local));
                vec4 n0 = texelFetch(ActorbotInstances, base + 3);
                normal = vec3(dot(n0.xyz, Normal),
                              dot(texelFetch(ActorbotInstances, base + 4).xyz, Normal),
                              dot(texelFetch(ActorbotInstances, base + 5).xyz, Normal));
                if (n0.w < 0.5 && dot(normal, normal) > 0.0) normal = normalize(normal);
                normal = trunc(clamp(normal, -1.0, 1.0) * 127.0) / 127.0;
                vec4 lightOverlay = texelFetch(ActorbotInstances, base + 6);
                color = UV1.x == 0 ? vec4(1.0) : texelFetch(ActorbotInstances, base + 6 + UV1.x);
                light = ivec2(lightOverlay.xy);
                overlay = ivec2(lightOverlay.zw);
                uv0 = UV0;
            }
            """;

    /** crowd_instanced_player.vsh (bodies, armour, trims, capes, shields). */
    private static final String PLAYER = """
            layout(location = 0) in vec3 Position;   // part-local position
            layout(location = 2) in vec2 UV0;        // texture UV in [0,1]
            layout(location = 4) in ivec2 UV2;       // x = part index
            layout(location = 5) in vec3 Normal;     // part-local face normal
            uniform samplerBuffer ActorbotInstances;
            uniform samplerBuffer ActorbotPoses;
            """ + SIGNATURE + """
             {
                int base = gl_InstanceIndex * ACTORBOT_STRIDE;
                vec4 atlas = texelFetch(ActorbotInstances, base);
                vec4 lightOverlay = texelFetch(ActorbotInstances, base + 1);
                color = texelFetch(ActorbotInstances, base + 2);
                int part = int(atlas.w) * ACTORBOT_POSE_STRIDE + UV2.x * 6;
                vec4 local = vec4(Position, 1.0);
                position = vec3(dot(texelFetch(ActorbotPoses, part), local),
                                dot(texelFetch(ActorbotPoses, part + 1), local),
                                dot(texelFetch(ActorbotPoses, part + 2), local));
                vec4 n0 = texelFetch(ActorbotPoses, part + 3);
                normal = vec3(dot(n0.xyz, Normal),
                              dot(texelFetch(ActorbotPoses, part + 4).xyz, Normal),
                              dot(texelFetch(ActorbotPoses, part + 5).xyz, Normal));
                if (n0.w < 0.5 && dot(normal, normal) > 0.0) normal = normalize(normal);
                normal = trunc(clamp(normal, -1.0, 1.0) * 127.0) / 127.0;
                light = ivec2(lightOverlay.xy);
                overlay = ivec2(lightOverlay.zw);
            #ifdef ACTORBOT_SEPARATE_V_SCALE
                uv0 = atlas.xy + UV0 * vec2(atlas.z, texelFetch(ActorbotInstances, base + 3).x);
            #else
                uv0 = atlas.xy + UV0 * atlas.z;
            #endif
            }
            """;

    /** crowd_instanced_glint.vsh (vanilla glint reads Position and UV0 only). */
    private static final String GLINT = """
            layout(location = 0) in vec3 Position;   // part-local position
            layout(location = 2) in vec2 UV0;        // texture UV in [0,1]
            layout(location = 4) in ivec2 UV2;       // x = part index
            uniform samplerBuffer ActorbotInstances;
            uniform samplerBuffer ActorbotPoses;
            """ + SIGNATURE + """
             {
                int base = gl_InstanceIndex * ACTORBOT_STRIDE;
                vec4 atlas = texelFetch(ActorbotInstances, base);
                int part = int(atlas.w) * ACTORBOT_POSE_STRIDE + UV2.x * 6;
                vec4 local = vec4(Position, 1.0);
                position = vec3(dot(texelFetch(ActorbotPoses, part), local),
                                dot(texelFetch(ActorbotPoses, part + 1), local),
                                dot(texelFetch(ActorbotPoses, part + 2), local));
            #ifdef ACTORBOT_SEPARATE_V_SCALE
                uv0 = atlas.xy + UV0 * vec2(atlas.z, texelFetch(ActorbotInstances, base + 3).x);
            #else
                uv0 = UV0;
            #endif
                color = vec4(1.0);
                normal = vec3(0.0, 1.0, 0.0);
                light = ivec2(0);
                overlay = ivec2(0);
            }
            """;
}
