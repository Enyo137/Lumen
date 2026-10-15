layout(std140) uniform LumenShadow {
    mat4 shadowViewProjection;
    mat4 inverseShadowViewProjection;
    vec4 shadowMapInfo; // resolution, inverse resolution, half-width in blocks, active
    vec4 shadowLight;   // direction toward sun, reserved
    vec4 shadowBias;    // receiver bias, raster slope bias, raster constant bias, reserved
};
uniform sampler2D ShadowDepth;
// Camera-relative world position. Conventional depth: near=0, far/clear=1.
float lumenShadowVisibility(vec3 cameraRelativePosition) {
    if (shadowMapInfo.w == 0.0) return 1.0;
    vec4 projected = shadowViewProjection * vec4(cameraRelativePosition, 1.0);
    vec3 coordinate = projected.xyz / projected.w;
    coordinate.xy = coordinate.xy * 0.5 + 0.5;
    if (any(lessThan(coordinate, vec3(0))) || any(greaterThan(coordinate, vec3(1)))) return 1.0;
    float visibility = 0.0;
    for (int y=-1; y<=1; y++) for (int x=-1; x<=1; x++) {
        vec2 uv = coordinate.xy + vec2(x,y) * shadowMapInfo.y;
        if (any(lessThan(uv,vec2(0))) || any(greaterThan(uv,vec2(1)))) visibility += 1.0;
        else visibility += coordinate.z - shadowBias.x <= texture(ShadowDepth,uv).r ? 1.0 : 0.0;
    }
    return visibility / 9.0;
}
