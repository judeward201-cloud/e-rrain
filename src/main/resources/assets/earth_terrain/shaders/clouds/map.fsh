#version 330

// This frame's cloud map: on its way from the old weather to the new one, with the height of the deck added.
// r: underside (above RefY), g: thickness, b: thickness of the anvil, a: brightness of the underside.
uniform sampler2D OldMap;
uniform sampler2D NewMap;
uniform sampler2D BaseTex;
// Per node: thickness of the rain per block, and that times its share of snow.
uniform sampler2D RainTex;
// Per node: thickness of the fog per block, and the Y of its top.
uniform sampler2D FogTex;
uniform float Morph;
uniform float RefY;
// First column of the player's surroundings, and where it is on the weather's nodes.
uniform vec2 FirstColumn;
uniform vec2 BaseAt;

layout(location = 0) out vec4 column;
// The rain under this column: thickness per block, share of snow, underside and brightness of the cloud it falls from.
layout(location = 1) out vec4 rain;
layout(location = 2) out vec4 fog; // thickness, top above RefY

const float COLUMNS = 512.0, CELL = 16.0;

float node(vec2 p) {
    vec2 size = vec2(textureSize(BaseTex, 0));
    p = clamp(p, vec2(0.0), size - 1.001);
    ivec2 i = ivec2(p);
    vec2 f = p - vec2(i);
    return mix(mix(texelFetch(BaseTex, i, 0).r, texelFetch(BaseTex, i + ivec2(1, 0), 0).r, f.x),
               mix(texelFetch(BaseTex, i + ivec2(0, 1), 0).r, texelFetch(BaseTex, i + ivec2(1, 1), 0).r, f.x), f.y);
}

// Between the nodes with a soft curve (B-spline), so that squares of 256 blocks don't show.
vec2 soft(sampler2D tex, vec2 p) {
    vec2 size = vec2(textureSize(tex, 0));
    vec2 i = floor(p), f = p - i, g = 1.0 - f;
    vec2 a = g * g * g / 6.0, b = 2.0 / 3.0 - f * f * (2.0 - f) / 2.0, c = 2.0 / 3.0 - g * g * (2.0 - g) / 2.0, d = f * f * f / 6.0;
    vec2 low = a + b, high = c + d, from = (i - 0.5 + b / low) / size, to = (i + 1.5 + d / high) / size;
    return low.y * (low.x * textureLod(tex, from, 0.0).rg + high.x * textureLod(tex, vec2(to.x, from.y), 0.0).rg)
         + high.y * (low.x * textureLod(tex, vec2(from.x, to.y), 0.0).rg + high.x * textureLod(tex, to, 0.0).rg);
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
    vec2 at = BaseAt + from * CELL / 256.0;
    column.r += node(at) - RefY;
    // None under a gap in the clouds.
    vec2 wet = soft(RainTex, at);
    fog = vec4(soft(FogTex, at) - vec2(0.0, RefY), 0.0, 0.0);
    rain = vec4(wet.x * smoothstep(3.0, 24.0, column.g), wet.x > 0.0 ? wet.y / wet.x : 0.0, column.r, column.a);
}
