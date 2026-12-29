#version 150

// Puts the finished cloud picture into the world, each pixel at the cloud's place in the game's depth, so nearer blocks
// hide it.
in vec2 uv;

uniform sampler2D CloudColor;
uniform sampler2D CloudDepth;
// The game's projection: clip depth = x + y / distance.
uniform vec2 GameDepth;

out vec4 fragColor;

const float NEAR = 0.5, FAR = 20000.0;

void main() {
    vec4 c = texture(CloudColor, uv);
    if (c.a <= 0.0) discard;
    float ndc = texture(CloudDepth, uv).r * 2.0 - 1.0;
    float dist = 2.0 * FAR * NEAR / (FAR + NEAR - ndc * (FAR - NEAR));
    gl_FragDepth = clamp((GameDepth.x + GameDepth.y / dist) * 0.5 + 0.5, 0.0, 1.0);
    fragColor = c;
}
