#version 330

uniform mat4 ToClip;

in vec3 Position;
in vec2 UV0;
in vec4 Color;

out vec2 at;
out vec4 tint;
out float far;

void main() {
    gl_Position = ToClip * vec4(Position, 1.0);
    far = length(Position);
    at = UV0;
    tint = Color;
}
