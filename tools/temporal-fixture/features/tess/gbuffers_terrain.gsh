#version 430 compatibility
layout(triangles) in;
layout(triangle_strip, max_vertices=3) out;
in vec3 evaluated[];
out vec3 generated;
void main() {
    for (int i = 0; i < 3; ++i) {
        gl_Position = gl_in[i].gl_Position;
        generated = evaluated[i];
        EmitVertex();
    }
    EndPrimitive();
}
