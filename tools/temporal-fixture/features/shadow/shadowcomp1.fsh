#version 430 compatibility
/* RENDERTARGETS: 0,1 */
uniform sampler2D shadowcolor1;
const bool colortex1MipmapEnabled = true;
layout(std430, binding=0) buffer Witness { vec4 captured; };
layout(location=0) out vec4 discarded;
layout(location=1) out vec4 combined;
void main() {
    discarded = vec4(0.0);
    combined = captured + textureLod(shadowcolor1, vec2(0.5), 2.0);
}
