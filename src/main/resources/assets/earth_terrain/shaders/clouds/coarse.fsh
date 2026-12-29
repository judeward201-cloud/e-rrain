#version 330

// Lowest and highest cloud in squares of 8 x 8 columns and a little around them, so rays can skip clear air.
uniform sampler2D Map;

out vec2 range;

void main() {
    ivec2 corner = ivec2(gl_FragCoord.xy) * 8;
    range = vec2(1e5, -1e5);
    for (int j = -3; j < 11; j++) for (int i = -3; i < 11; i++) {
        vec4 c = texelFetch(Map, (corner + ivec2(i, j)) & 511, 0);
        if (c.g > 2.0) range = vec2(min(range.x, c.r - 12.0), max(range.y, c.r + c.g + min(c.g, 120.0) * 0.35));
        if (c.b > 2.0) range = vec2(min(range.x, c.r + 960.0 - c.b - 16.0), max(range.y, c.r + 1010.0));
    }
}
