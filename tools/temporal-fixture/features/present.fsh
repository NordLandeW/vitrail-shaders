#version 430 compatibility
in vec2 uv;
uniform sampler2D colortex0;
out vec4 color;
void main() { color = texture(colortex0, uv); }
