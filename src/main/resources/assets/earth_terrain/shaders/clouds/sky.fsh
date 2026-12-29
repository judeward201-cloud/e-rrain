#version 330

// The grey of cloud over the game's sky: overhead that of the weather here, at the horizon that of the weather there. See SkyRing.
uniform mat4 FromClip;
uniform vec2 Here;      // grey and storm at this place
uniform vec2 Ring[16];  // toward east, then on toward south
uniform vec3 Grey;      // under a deck without a storm

in vec2 uv;
out vec4 color;

void main() {
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 a = FromClip * vec4(ndc, -1.0, 1.0), b = FromClip * vec4(ndc, 0.9, 1.0);
    vec3 dir = normalize(b.xyz / b.w - a.xyz / a.w);
    float p = (atan(dir.z, dir.x) / 6.2831853 + 1.0) * 16.0, t = fract(p);
    int i = int(floor(p)) & 15;
    vec2 there = mix(Ring[i], Ring[(i + 1) & 15], t * t * (3.0 - 2.0 * t));
    vec2 look = mix(there, Here, smoothstep(0.08, 0.6, dir.y));
    color = vec4(Grey * (1.0 - 0.62 * look.y), min(0.97, look.x * 0.95));
    if (color.a < 0.004) discard;
}
