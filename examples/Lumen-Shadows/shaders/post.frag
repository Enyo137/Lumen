#version 450
#include "lib/uniforms.glsl"
#include "lib/shadow.glsl"
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 color;
layout(location=1) out vec4 debugData;
uniform sampler2D SceneColor;
uniform sampler2D WorldDepth;
uniform sampler2D HandDepth;
void main() {
    vec4 scene = texture(SceneColor,LumenUV);
    float depth = texture(WorldDepth,LumenUV).r;
    float visibility = 1.0;
    bool world = depth > 0.0 && texture(HandDepth,LumenUV).r == 0.0;
    if (world) {
        vec4 position = inverseProjection * vec4(LumenUV * 2.0 - 1.0, depth, 1.0);
        position /= position.w;
        vec3 relative = (inverseViewRotation * vec4(position.xyz,1.0)).xyz;
        visibility = lumenShadowVisibility(relative);
    }
    debugData = vec4(visibility, depth, shadowMapInfo.w, world ? 1.0 : 0.0);
#if VIEW == 2
    color = vec4(vec3(texture(ShadowDepth,LumenUV).r),1.0);
#elif VIEW == 1
    color = world ? vec4(vec3(visibility),1.0) : scene;
#else
    color = vec4(scene.rgb * (0.45 + 0.55 * visibility),scene.a);
#endif
}
