#version 330

uniform sampler2D Tex;

uniform vec3 HazeColor;
uniform float Sight;

in vec2 at;
in vec4 tint;
in float far;
out vec4 color;

void main() {
    color = texture(Tex, at) * tint;
    color.rgb = mix(color.rgb, HazeColor, smoothstep(0.1 * Sight, Sight, far));
    if (color.a < 0.02) discard;
}
