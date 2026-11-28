#version 430 compatibility
layout(local_size_x=1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
layout(rgba8) uniform readonly image2D shadowcolorimg1;
layout(std430, binding=0) buffer Witness { vec4 captured; };
void main() { captured.b = imageLoad(shadowcolorimg1, ivec2(7)).b * 0.5; }
