#version 450
in vec2 LumenGeometryUV;in vec4 LumenGeometryColor;in vec2 LumenGeometryLight;
#if LUMEN_GEOMETRY_TEXTURED
uniform sampler2D LumenGeometryTexture;
#endif
layout(location=0) out vec4 scene;layout(location=1) out vec4 data;
void main(){
#if LUMEN_GEOMETRY_TEXTURED
scene=texture(LumenGeometryTexture,LumenGeometryUV)*LumenGeometryColor;
#else
scene=LumenGeometryColor;
#endif
scene.rgb*=max(LumenGeometryLight.y,0.4);if(scene.a<0.1)discard;data=vec4(float(LUMEN_GEOMETRY_STAGE),1,1,1);}
