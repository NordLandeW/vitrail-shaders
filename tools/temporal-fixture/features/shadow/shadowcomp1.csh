#version 430 compatibility
layout(local_size_x=1, local_size_y=1, local_size_z=1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
uniform sampler2D shadowcolor0;
layout(std430, binding=0) buffer Witness { vec4 captured; };
void main() {
    captured = texelFetch(shadowcolor0, ivec2(7), 0);
}
