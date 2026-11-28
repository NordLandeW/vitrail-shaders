#version 430 compatibility
layout(local_size_x=1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
layout(std430, binding=0) buffer Witness { vec4 captured; };
void main() { captured.b *= 2.0; }
