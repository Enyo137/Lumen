#version 450
// Native attributes, animation and pose decoding execute before this function.
vec3 LumenShadowVertex(vec3 position) {
    imageAtomicAdd(LumenImage_vertexCasters,ivec2(0),1u);
    return position+vec3(0.0,DISPLACE,0.0);
}
