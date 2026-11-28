#version 430 compatibility
/* RENDERTARGETS: 0,1 */
uniform int frameCounter;
layout(location=0) out vec4 first;
layout(location=1) out vec4 second;
void main() {
    first = vec4(float(frameCounter % 2), 0.25, 0.0, 1.0);
    second = vec4(0.0, 0.0, 0.75, 1.0);
}
