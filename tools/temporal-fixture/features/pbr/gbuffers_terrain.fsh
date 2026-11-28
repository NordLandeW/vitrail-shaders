#version 430 compatibility
/* RENDERTARGETS: 0 */
in vec2 uv;
uniform sampler2D gtexture, normals, specular;
out vec4 color;
void main() { color = vec4(texture(gtexture, uv).r, texture(normals, uv).r, texture(specular, uv).r, 1.0); }
