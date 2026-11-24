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

    /** Minecraft 26.2: gl_InstanceID on OpenGL, gl_InstanceIndex under glslang's Vulkan semantics (vanilla also maps one to the other). */
    private static final String INSTANCE = "#ifdef VULKAN\n#define LUMEN_CROWD_INSTANCE gl_InstanceIndex\n#else\n#define LUMEN_CROWD_INSTANCE gl_InstanceID\n#endif\n";

    /**
     * Every crowd mesh is in the entity vertex format, and every attribute of it must be declared, in
     * format order, even when unused: Minecraft 26.2's Vulkan backend (IntermediaryShaderModule.rebind)
     * numbers vertex inputs by counting only the format attributes the shader declares, while the
     * pipeline's vertex layout keeps every attribute at its format index. Leaving one out shifts every
     * later input onto the wrong data (packs' wrapped item/entity shaders drew nothing: UV0 read Color).
     */
    private static final String ATTRIBUTES = """
            in vec3 Position;
            in vec4 Color;      // unused (instance tint)
            in vec2 UV0;
            in ivec2 UV1;       // item: x = tint layer + 1, 0 = untinted; player: unused
            in ivec2 UV2;       // player/glint: x = part index; item: unused
            in vec3 Normal;
            """;

    private static final String SIGNATURE =
            "void lumen_crowdInputs(out vec3 position, out vec4 color, out vec2 uv0, out ivec2 overlay, out ivec2 light, out vec3 normal)";

    /** crowd_instanced_item.vsh. */
    private static final String ITEM = INSTANCE + ATTRIBUTES + """
            uniform samplerBuffer ActorbotInstances;
            """ + SIGNATURE + """
             {
                int base = LUMEN_CROWD_INSTANCE * ACTORBOT_STRIDE;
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
    private static final String PLAYER = INSTANCE + ATTRIBUTES + """
            uniform samplerBuffer ActorbotInstances;
            uniform samplerBuffer ActorbotPoses;
            """ + SIGNATURE + """
             {
                int base = LUMEN_CROWD_INSTANCE * ACTORBOT_STRIDE;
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
    private static final String GLINT = INSTANCE + ATTRIBUTES + """
            uniform samplerBuffer ActorbotInstances;
            uniform samplerBuffer ActorbotPoses;
            """ + SIGNATURE + """
             {
                int base = LUMEN_CROWD_INSTANCE * ACTORBOT_STRIDE;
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
