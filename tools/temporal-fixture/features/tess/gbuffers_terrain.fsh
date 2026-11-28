#version 430 compatibility
/* RENDERTARGETS: 0 */
in vec3 generated;
out vec4 color;
void main() { color = vec4(generated, 1.0); }
