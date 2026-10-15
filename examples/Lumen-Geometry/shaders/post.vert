#version 330 core
out vec2 LumenUV;
void main() {
    LumenUV = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    gl_Position = vec4(LumenUV * 2.0 - 1.0, 0.0, 1.0);
}
