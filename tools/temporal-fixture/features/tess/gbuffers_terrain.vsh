#version 430 compatibility
out float cornerTag;
void main() { cornerTag = 0.125; gl_Position = ftransform(); }
