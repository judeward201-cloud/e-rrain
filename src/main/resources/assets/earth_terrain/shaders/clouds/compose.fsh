#version 330

// Brings the small cloud picture up to the screen's size without letting clouds bleed over the edges of blocks.
uniform sampler2D Cloud;
uniform sampler2D Place;
uniform sampler2D Rain; // goes over the cloud
uniform sampler2D SceneDepth; // before water and glass
uniform sampler2D NowDepth;   // the same in the first part; with water and glass in the second
uniform sampler2D DhDepthTex;
uniform vec2 GameDepth;
uniform vec4 DhDepth;
uniform mat4 FromClip;
uniform vec4 ClipW;
uniform int Scale;
// 0: everything after water and glass, with the light of a shader pack.
// 1: pixels with nothing of the game in them, before water and glass. 2: the rest, after.
uniform int Part;

// With a pack: what it makes of a sunlit and of a shaded cloud, over the view.
uniform sampler2D Lit;
uniform sampler2D Shaded;
// 1: Cloud and Place are the blocky clouds' colour and depth, at full size. Only with a pack.
uniform int Blocky;
// The camera is in a blocky cloud: how much, and how bright that cloud is.
uniform vec2 Inside;

in vec2 uv;
out vec4 color;

const float FAR_AWAY = 1e5;

// Lightning inside a cloud (blue): its own light, not the pack's.
vec3 glow(vec4 c) {
    // Never brighter than white, or a pack's bloom would blow it up.
    return vec3(0.72, 0.82, 1.0) * c.a * (1.0 - exp(-1.9 * c.b / max(c.a, 1e-4)));
}

// Sunlight and sky light (red and green, times a) in the pack's colours.
vec3 packLight(vec2 share, float a, float gain) {
    vec2 s = share / max(a, 1e-4);
    // Packs light a cloud for a clear day: thick cloud and storms need deeper shade to look heavy.
    if (s.x < 1.0) s.x = pow(max(s.x, 0.0), 1.7);
    s.y = mix(0.22, 1.0, s.y);
    return a * (texture(Lit, uv).rgb * s.x * gain + texture(Shaded, uv).rgb * s.y * (1.0 - min(s.x, 1.0)));
}

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    float before = texelFetch(SceneDepth, px, 0).r, now = texelFetch(NowDepth, px, 0).r;
    bool sky = before >= 1.0, covered = sky && now < 1.0;
    if (Part != 0 && (Part == 1 ? !sky : sky && !covered)) discard;

    vec2 ndc = uv * 2.0 - 1.0;
    vec4 a = FromClip * vec4(ndc, -1.0, 1.0), b = FromClip * vec4(ndc, 0.9, 1.0);
    float perRay = dot(ClipW.xyz, normalize(b.xyz / b.w - a.xyz / a.w));
    float dist = FAR_AWAY;
    if (now < 1.0) dist = GameDepth.y / (now * 2.0 - 1.0 - GameDepth.x);
    if (DhDepth.w > 0.5) {
        float e = texelFetch(DhDepthTex, px, 0).r;
        if (DhDepth.w > 1.5 ? e > 0.0 : e < 1.0) dist = min(dist, DhDepth.y / ((DhDepth.z > 0.5 ? e : e * 2.0 - 1.0) - DhDepth.x));
    }
    dist = min(dist / perRay, FAR_AWAY);

    float real = dist, behind = 0.0;
    if (Part == 0 && covered) {
        if (dist < 0.3) discard; // the hand
        // Glass or water with only sky behind it: the cloud behind can't be drawn before it here, so it shows through faintly.
        behind = 0.7;
        dist = FAR_AWAY;
    }
    if (Blocky == 1) {
        color = texelFetch(Cloud, px, 0);
        float ndc = texelFetch(Place, px, 0).r * 2.0 - 1.0, far = 2.0 * 20000.0 * 0.5 / (20000.5 - ndc * 19999.5) / perRay;
        if (far > real) color.a *= behind;
        color.rgb *= color.a;
        color.rgb = packLight(color.rg, color.a, 0.6) + glow(color);
        // Things fade out within the cloud the camera is in.
        float veil = Inside.x * (1.0 - exp(-0.096 * real));
        vec3 around = texture(Shaded, uv).rgb * mix(0.4, 1.0, Inside.y);
        color = color * (1.0 - veil) + vec4(around, 1.0) * veil;
        if (color.a < 0.002) discard;
        return;
    }

    vec2 at = gl_FragCoord.xy / float(Scale) - 0.5;
    ivec2 corner = ivec2(floor(at)), last = textureSize(Cloud, 0) - 1;
    vec2 f = at - vec2(corner);
    vec4 sum = vec4(0.0), wet = vec4(0.0);
    float weight = 1e-6, wetWeight = 1e-6;
    for (int j = -1; j <= 2; j++) for (int i = -1; i <= 2; i++) {
        ivec2 q = clamp(corner + ivec2(i, j), ivec2(0), last);
        vec2 ends = texelFetch(Place, q, 0).rg;
        vec4 c = texelFetch(Cloud, q, 0);
        vec2 tent = max(vec2(0.0), 2.0 - abs(vec2(i, j) - f));
        float w = tent.x * tent.y;
        float off = abs(ends.x - dist) / (0.04 * min(dist, ends.x) + 0.5), same = w / (1.0 + off * off * 200.0);
        vec4 r = texelFetch(Rain, q, 0);
        // The march didn't know the water: less rain in front of it than in front of the ground below, or of the sky.
        if (r.a > 0.0 && real < 0.9 * ends.x) r *= (1.0 - pow(1.0 - min(r.a, 0.999), real / min(ends.x, 3000.0))) / r.a;
        wet += r * same;
        wetWeight += same;
        // A ray that ended elsewhere still counts if its cloud is in front of both ends.
        if (ends.y > 0.95 * min(dist, ends.x)) {
            w = same;
            if (ends.y > dist) c = vec4(0.0);
        }
        if (behind > 0.0 && ends.y > real) c *= behind;
        sum += c * w;
        weight += w;
    }
    color = sum / weight;
    wet /= wetWeight;
    if (max(color.a, wet.a) < 0.002) discard;
    if (Part == 0) {
        // A pack's sun is many times brighter than white: even 3% of it would shine through a thick cloud.
        color *= min(1.12, 1.0 / max(color.a, 1e-4));
        color.rgb = packLight(color.rg, color.a, 1.0) + glow(color);
        wet.rgb = packLight(wet.rg, wet.a, 1.0) + glow(wet);
    }
    color = wet + color * (1.0 - wet.a);
}
