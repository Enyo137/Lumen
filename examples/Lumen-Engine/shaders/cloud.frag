#version 450
in vec4 LumenGeometryColor;
layout(location=0) out vec4 scene;layout(location=1) out vec4 data;
void main(){scene=LumenGeometryColor;data=vec4(5,1,1,1);}
