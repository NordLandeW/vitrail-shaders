#version 430 compatibility
/* RENDERTARGETS: 4 */
in float alpha;
in float brightness;
uniform int renderStage;
out vec4 marker;
void main() {
    bool halo = alpha < 0.5;
    if (halo && mod(floor(gl_FragCoord.y), 16.0) < 8.0) discard;
    marker = vec4(halo ? 0.25 : 0.75, float(renderStage + 1) / 32.0, brightness, 1.0);
}
