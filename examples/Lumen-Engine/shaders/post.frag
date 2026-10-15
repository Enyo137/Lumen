#version 450
layout(location=0) in vec2 LumenUV;
layout(location=0) out vec4 scene;
uniform sampler2D SceneColor;
void main(){scene=texture(SceneColor,LumenUV);}
