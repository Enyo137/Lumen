#version 450
in vec2 LumenGeometryUV;in vec4 LumenGeometryColor;in vec2 LumenGeometryLight;
uniform sampler2D LumenGeometryTexture;
layout(location=0) out vec4 scene;layout(location=1) out vec4 data;
void main(){scene=texture(LumenGeometryTexture,LumenGeometryUV)*LumenGeometryColor;scene.rgb*=max(LumenGeometryLight.y,0.4);if(scene.a<0.1)discard;data=vec4(float(LUMEN_GEOMETRY_STAGE),1,1,1);}
