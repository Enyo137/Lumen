#version 330 core
uniform sampler2D SceneColor;
uniform sampler2D Data;
uniform sampler2D Normals;
uniform sampler2D Specular;
uniform sampler2D Tangents;
in vec2 LumenUV;
layout(location=0) out vec4 result;
void main() {
    vec3 color=texture(SceneColor,LumenUV).rgb;
    vec4 material=texture(Data,LumenUV);
    if(material.a>0.5) {
#if VIEW == 1
        color=material.r==101.0 ? vec3(0.9,0.9,0.4) : material.r==201.0 ? vec3(1,0.3,0.3) : material.r==301.0 ? vec3(0.3,1,0.3) : material.r==401.0 ? vec3(0.3,0.5,1) : vec3(0.15);
#elif VIEW == 2
        color=texture(Normals,LumenUV).xyz*0.5+0.5;
#elif VIEW == 3
        color=texture(Specular,LumenUV).rgb;
#elif VIEW == 4
        color=texture(Tangents,LumenUV).xyz*0.5+0.5;
#endif
    }
    result=vec4(color,1);
}
