#version 430 compatibility
/* RENDERTARGETS: 4 */
in vec2 uv;
uniform sampler2D colortex4;
out vec4 published;
void main() {
    published = texture(colortex4, uv);
    if (published.r > 0.7) published.r = 0.5;
}
