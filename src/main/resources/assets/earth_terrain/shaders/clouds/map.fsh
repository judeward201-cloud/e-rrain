#version 330

// This frame's cloud map: on its way from the old weather to the new one, with the height of the deck added.
// r: underside (above RefY), g: thickness, b: thickness of the anvil, a: brightness of the underside.
uniform sampler2D OldMap;
uniform sampler2D NewMap;
uniform sampler2D BaseTex;
uniform float Morph;
uniform float RefY;
// First column of the player's surroundings, and where it is on the weather's nodes.
uniform vec2 FirstColumn;
uniform vec2 BaseAt;

out vec4 column;

const float COLUMNS = 512.0, CELL = 16.0;

float node(vec2 p) {
    vec2 size = vec2(textureSize(BaseTex, 0));
    p = clamp(p, vec2(0.0), size - 1.001);
    ivec2 i = ivec2(p);
    vec2 f = p - vec2(i);
    return mix(mix(texelFetch(BaseTex, i, 0).r, texelFetch(BaseTex, i + ivec2(1, 0), 0).r, f.x),
               mix(texelFetch(BaseTex, i + ivec2(0, 1), 0).r, texelFetch(BaseTex, i + ivec2(1, 1), 0).r, f.x), f.y);
}

void main() {
    ivec2 here = ivec2(gl_FragCoord.xy);
    // Softened over the neighbours: otherwise a cloud of one column becomes a sharp cone.
    column = vec4(0.0);
    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
        ivec2 at = (here + ivec2(i, j)) & 511;
        column += mix(texelFetch(OldMap, at, 0), texelFetch(NewMap, at, 0), Morph) * float((2 - abs(i)) * (2 - abs(j))) / 16.0;
    }
    // Seen as a soft shape a fair-weather cloud looks flatter than its block twin: let it tower a little.
    column.g *= 1.0 + 0.7 * smoothstep(0.6, 0.85, column.a) * (1.0 - smoothstep(150.0, 400.0, column.g));
    // The map wraps around: find which column near the player this texel stands for.
    vec2 from = mod(vec2(here) - FirstColumn, COLUMNS);
    column.r += node(BaseAt + from * CELL / 256.0) - RefY;
}
