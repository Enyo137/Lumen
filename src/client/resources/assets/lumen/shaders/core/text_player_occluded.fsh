#version 330

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#moj_import <minecraft:fog.glsl>
#endif

#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

// Lumen: vanilla core/text.fsh (Minecraft 26.2) for see-through name tags, except a tag pixel is
// dropped where an instanced player is nearer than the tag and is what the camera sees there (its
// depth matches the scene's), so player bodies hide tags behind them while walls and water still don't.
uniform sampler2D LumenPlayerDepth;
uniform sampler2D LumenSceneDepth;

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
in float sphericalVertexDistance;
in float cylindricalVertexDistance;
#endif

in vec4 vertexColor;
in vec2 texCoord0;

out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    // Depth is reversed (near = 1, far = 0; no player = 0). A player in front of the tag, and the
    // nearest thing the camera sees at this pixel (matching the scene depth), hides the tag here.
    float playerDepth = texelFetch(LumenPlayerDepth, pixel, 0).r;
    if (playerDepth > gl_FragCoord.z && playerDepth >= texelFetch(LumenSceneDepth, pixel, 0).r - 1e-6) {
        discard;
    }

#ifdef IS_GRAYSCALE
    vec4 texColor = texture(Sampler0, texCoord0).rrrr;
#else
    vec4 texColor = texture(Sampler0, texCoord0);
#endif

#ifdef IS_SEE_THROUGH
    vec4 color = texColor * vertexColor;
#else
    vec4 color = texColor * vertexColor * ColorModulator;
#endif
    if (color.a < 0.1) {
        discard;
    }

#ifdef IS_SEE_THROUGH
    fragColor = color * ColorModulator;
#elif defined(IS_GUI)
    fragColor = color;
#else
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
#endif
}
