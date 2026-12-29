#version 150

// Heights are relative to the cloud base. Position is where the vertex is going, UV2.x the height it comes from.
in vec3 Position;
in vec4 Color;   // brightness: r now, g before
in ivec2 UV1;    // from here to the middle of the column
in ivec2 UV2;    // y: 0 steady, 1 the column grows, 2 it shrinks

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
// 0 at the old state, 1 at the new one.
uniform float Morph;
// Deck heights per weather node; the node under the mesh centre; nodes per block; blocks per patch.
uniform sampler2D BaseTex;
uniform vec2 BaseAt;
uniform float Patch;

out float shade;
out vec3 viewPos;

// Clouds have their own depth buffer, from half a block to 20,000: the game's ends at the far plane.
const float NEAR = 0.5, FAR = 20000.0;

float node(vec2 p) {
    vec2 size = vec2(textureSize(BaseTex, 0));
    p = clamp(p, vec2(0.0), size - 1.001);
    ivec2 i = ivec2(p);
    vec2 f = p - vec2(i);
    return mix(mix(texelFetch(BaseTex, i, 0).r, texelFetch(BaseTex, i + ivec2(1, 0), 0).r, f.x),
               mix(texelFetch(BaseTex, i + ivec2(0, 1), 0).r, texelFetch(BaseTex, i + ivec2(1, 1), 0).r, f.x), f.y);
}

// Same as CloudBase.patchAt.
float base(vec2 p) {
    vec2 c = floor(p / Patch) * Patch, f = (p - c) / Patch;
    vec2 n = BaseAt + c / 256.0, s = vec2(Patch / 256.0, 0.0);
    return mix(mix(node(n), node(n + s.xy), f.x), mix(node(n + s.yx), node(n + s.xx), f.x), f.y);
}

void main() {
    vec3 p = vec3(Position.x, mix(float(UV2.x), Position.y, Morph), Position.z);
    if (UV2.y != 0) p.xz += vec2(UV1) * (UV2.y == 1 ? 1.0 - Morph : Morph);
    p.y += base(p.xz);
    vec4 view = ModelViewMat * vec4(p, 1.0);
    gl_Position = ProjMat * view;
    gl_Position.z = (gl_Position.w * (FAR + NEAR) - 2.0 * FAR * NEAR) / (FAR - NEAR);
    viewPos = view.xyz;
    shade = mix(Color.g, Color.r, Morph);
}
