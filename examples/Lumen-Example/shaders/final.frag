#version 450

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;
layout(set = 0, binding = 0) uniform sampler2D SceneColor;
layout(set = 0, binding = 1) uniform sampler2D SceneDepth;
layout(std140, set = 0, binding = 2) uniform LumenFrame {
    vec2 resolution;
    float elapsedSeconds;
    float reserved;
};

void main() {
    // Integer fetch preserves the game's Vulkan framebuffer orientation.
    ivec2 pixel = clamp(ivec2(gl_FragCoord.xy), ivec2(0), ivec2(resolution) - 1);
    vec4 scene = texelFetch(SceneColor, pixel, 0);
    float depth = texelFetch(SceneDepth, pixel, 0).r;
    float luma = dot(scene.rgb, vec3(0.2126, 0.7152, 0.0722));
    vec3 color = mix(vec3(luma), scene.rgb, 1.12);
    color = (color - 0.5) * 1.04 + 0.5;
    color *= vec3(1.03, 1.01, 0.98);
    // The game uses reverse-Z: zero represents the far plane / sky.
    float sky = 1.0 - smoothstep(0.0, 0.0005, depth);
    color = mix(color, scene.rgb, sky * 0.3);
    vec2 uv = gl_FragCoord.xy / resolution;
    float vignette = 1.0 - 0.14 * dot(uv - 0.5, uv - 0.5);
    fragColor = vec4(clamp(color * vignette, 0.0, 1.0), scene.a);
}
