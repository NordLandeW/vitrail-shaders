#version 430 compatibility
uniform sampler2D shadowcolor0, shadowcolor1;
layout(std430, binding=0) buffer Witness { vec4 captured; };
out vec4 color;
void main() {
    vec3 a = texelFetch(shadowcolor0, ivec2(7), 0).rgb;
    vec3 b = texelFetch(shadowcolor1, ivec2(7), 0).rgb;
    color = vec4(a.r == b.r ? a.r : 0.5, b.g, captured.b, 1.0);
}
