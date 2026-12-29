#version 330

// The clouds' shadow map: for every line of sunlight, named by where it crosses the height RefY of the cloud map, how much of the sun gets
// through (red), how high the clouds are that it meets (green) and whether it meets any (blue). Wraps around like the cloud map. Used by shade.fsh.
uniform sampler2D Map;
uniform vec3 Camera;
uniform vec3 LightDir;

in vec2 uv;
out vec4 color;

const float SPAN = 8192.0, ANVIL_TOP = 964.0, THICK = 0.05;

// Blocks that two stretches of height have in common.
float shared_(float a, float b, float from, float to) {
    return max(0.0, min(b, to) - max(a, from));
}

void main() {
    // As a place near the camera: past the end of the map there are no clouds, not those of the other side.
    vec2 q = mod(uv * SPAN - Camera.xz + SPAN * 0.5, SPAN) - SPAN * 0.5;
    vec2 slope = LightDir.xz / LightDir.y;
    // The height of the deck where the line meets it.
    float y = 0.0;
    for (int i = 0; i < 3; i++) y = textureLod(Map, (Camera.xz + q + slope * y) / SPAN, 0.0).r;
    float deck = y, depth = 0.0, at = 0.0, dy = 10.0;
    for (int i = 0; i < 14; i++) {
        vec2 p = q + slope * (y + dy * 0.5);
        if (max(abs(p.x), abs(p.y)) < SPAN * 0.5) {
            vec4 m = textureLod(Map, (Camera.xz + p) / SPAN, 0.0);
            // Billows eat into the column from above, see body() in march.fsh.
            float n = shared_(y, y + dy, m.r, m.r + m.g * 0.85 - 8.0);
            if (m.b > 3.0) n += 0.5 * shared_(y, y + dy, m.r + ANVIL_TOP - m.b, m.r + ANVIL_TOP);
            depth += n;
            at += n * y;
        }
        y += dy;
        dy *= 1.3;
    }
    float d = depth * THICK;
    // As in march.fsh: scattered light goes deeper than light that comes straight.
    color = vec4(0.6 * exp(-d * 0.7) + 0.28 * exp(-d * 0.2) + 0.12 * exp(-d * 0.05), depth > 0.0 ? at / depth : deck, smoothstep(1.0, 8.0, depth), 1.0);
}
