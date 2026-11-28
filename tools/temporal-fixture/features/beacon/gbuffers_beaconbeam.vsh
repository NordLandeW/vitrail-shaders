#version 430 compatibility
out float alpha;
out float brightness;
void main() {
    alpha = gl_Color.a;
    brightness = gl_MultiTexCoord1.x / 240.0;
    gl_Position = ftransform();
}
