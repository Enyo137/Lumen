#version 330 core
uniform sampler2D SceneColor;
uniform sampler2D Data;
uniform sampler2D Normals;
uniform sampler2D Albedo;
in vec2 LumenUV;
layout(location = 0) out vec4 result;
void main() {
    vec3 color = texture(SceneColor, LumenUV).rgb;
    float stage = texture(Data, LumenUV).r;
    if (stage > 0.5) {
#if VIEW == 1
        color = stage < 1.5 ? vec3(1.0,0.2,0.15) : stage < 2.5 ? vec3(0.2,1.0,0.25) : vec3(0.2,0.35,1.0);
#elif VIEW == 2
        color = texture(Normals, LumenUV).xyz * 0.5 + 0.5;
#elif VIEW == 3
        color = texture(Albedo, LumenUV).rgb;
#endif
    }
    result = vec4(color, 1.0);
}
