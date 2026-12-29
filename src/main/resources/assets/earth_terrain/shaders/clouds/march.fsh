#version 330

// The clouds at part of the screen's size: one ray per pixel through the cloud map.
uniform sampler2D Map;
uniform sampler2D Coarse;
uniform sampler3D Noise;
uniform sampler2D SceneDepth;
uniform sampler2D DhDepthTex;
// Clip depth = x + y / distance, for the game and Distant Horizons (z: 1 if it runs 0..1; w: 0 = none, 1 = forward, 2 = reversed).
uniform vec2 GameDepth;
uniform vec4 DhDepth;
uniform mat4 FromClip;
uniform vec4 ClipW;
// The camera in pattern space, y above the map's RefY.
uniform vec3 Camera;
uniform float Range;
uniform int Scale;
uniform int Steps;
uniform int LightSteps;
uniform vec3 LightDir;
uniform vec3 LightColor;
uniform vec3 SkyColor;
uniform vec3 HazeColor;
// 1 with a shader pack: the picture gets the share of sunlight (red) and of sky light (green), the pack colours them.
uniform int Pack;
// Savings, a bit each (test clients can turn them off to measure them): 1 far clouds take fewer light samples, 2 light is
// reused on every other cloudy sample, 4 fewer light samples once the ray is mostly opaque, 8 light samples skip the small curls.
uniform int Tune;

layout(location = 0) out vec4 cloud;  // colour times cover, cover
layout(location = 1) out vec2 place;  // distance the ray ended at, and the cloud's

const float SPAN = 8192.0, ANVIL_TOP = 964.0, THICK = 0.09, FAR_AWAY = 1e5;

// Distance to what stands at a screen pixel, along its ray.
float sceneAt(ivec2 px, float perRay) {
    float d = texelFetch(SceneDepth, px, 0).r, dist = FAR_AWAY;
    if (d < 1.0) dist = GameDepth.y / (d * 2.0 - 1.0 - GameDepth.x);
    if (DhDepth.w > 0.5) {
        float e = texelFetch(DhDepthTex, px, 0).r;
        if (DhDepth.w > 1.5 ? e > 0.0 : e < 1.0) dist = min(dist, DhDepth.y / ((DhDepth.z > 0.5 ? e : e * 2.0 - 1.0) - DhDepth.x));
    }
    return min(dist / perRay, FAR_AWAY);
}

// Blocks from the cloud's skin, positive inside; without the fine fraying. m: the column, high: height in it 0..1.
float body(vec3 p, out vec4 m, out float high, bool curls) {
    vec4 n = textureLod(Noise, p / 512.0, 0.0), k = curls ? textureLod(Noise, p / 256.0 + 0.19, 0.0) : vec4(0.5);
    // Bend the columns, in large and small curls: that gives steep sides and towers their billows.
    vec2 bend = (n.ba - 0.5) * 70.0 + (k.ba - 0.5) * 45.0 + (k.rg - 0.5) * 40.0;
    m = textureLod(Map, (p.xz + bend) / SPAN, 0.0);
    float billow = clamp((n.r - 0.3) * 2.2, 0.0, 1.0), h = p.y - m.r;
    // Fair clouds are lumpy; an overcast deck is a closed, smoother sheet.
    float uneven = min(m.g, 120.0) * mix(0.4, 1.0, smoothstep(0.55, 0.85, m.a));
    float top = m.g + uneven * (billow - 0.65) - h;
    float s = m.g < 3.0 ? -24.0 : min(top, h * 1.4 + 2.0 - (1.0 - billow) * 9.0);
    high = clamp(h / max(m.g, 60.0), 0.0, 1.0);
    if (m.b > 3.0) {
        float a = m.b * (0.2 + 0.35 * billow) - abs(h - ANVIL_TOP + m.b * 0.5);
        if (a > s) { s = a; high = 1.0; }
    }
    return s;
}

// The skin breaks up into small puffs, and into still smaller ones close by.
float fray(vec3 p, float s, float high, float t, vec4 m) {
    s -= (1.0 - textureLod(Noise, p / 128.0 + 0.37, 0.0).g) * mix(8.0, mix(14.0, 26.0, smoothstep(0.55, 0.85, m.a)), high);
    float near = 1.0 - smoothstep(250.0, 900.0, t);
    if (near > 0.0 && s < 12.0) s -= (0.6 - textureLod(Noise, p / 32.0, 0.0).g) * 7.0 * near;
    return s;
}

// How much light reaches p through the cloud, in n samples toward the light. Far clouds (past 1,200 blocks) take two
// fewer: they are hazed and small on screen, and the light samples are most of the cost of a cloudy pixel.
float shade(vec3 p, float jitter, int n) {
    float depth = 0.0, len = 9.0, at = 0.0;
    for (int i = 0; i < n; i++) {
        vec4 m; float high;
        float s = body(p + LightDir * (at + len * (0.4 + 0.4 * jitter)), m, high, (Tune & 8) == 0);
        depth += clamp((s - 7.0) / 12.0, 0.0, 1.0) * len;
        at += len;
        len *= 1.9;
    }
    depth *= THICK;
    // Light that is scattered many times goes deeper than light that comes straight.
    return 0.6 * exp(-depth * 0.7) + 0.28 * exp(-depth * 0.2) + 0.12 * exp(-depth * 0.05);
}

void main() {
    vec2 full = vec2(textureSize(SceneDepth, 0));
    ivec2 px = ivec2(gl_FragCoord.xy);
    vec2 ndc = (gl_FragCoord.xy * float(Scale)) / full * 2.0 - 1.0;
    vec4 a = FromClip * vec4(ndc, -1.0, 1.0), b = FromClip * vec4(ndc, 0.9, 1.0);
    vec3 dir = normalize(b.xyz / b.w - a.xyz / a.w);
    float perRay = dot(ClipW.xyz, dir);

    // Every other pixel looks at the nearest of the screen pixels it stands for, the rest at the farthest, so both sides
    // of an edge find a match when the picture goes up to full size.
    ivec2 last = ivec2(full) - 1, corner = px * Scale;
    float d0 = sceneAt(min(corner, last), perRay), d1 = sceneAt(min(corner + ivec2(Scale - 1, 0), last), perRay);
    float d2 = sceneAt(min(corner + ivec2(0, Scale - 1), last), perRay), d3 = sceneAt(min(corner + Scale - 1, last), perRay);
    float scene = ((px.x + px.y) & 1) == 0 ? min(min(d0, d1), min(d2, d3)) : max(max(d0, d1), max(d2, d3));

    float jitter = fract(52.9829189 * fract(dot(vec2(px), vec2(0.06711056, 0.00583715))));
    float end = min(scene, Range), t = 0.0, through = 1.0, seen = 0.0;
    vec3 light = vec3(0.0);
    bool fresh = true;
    // Forward scattering: cloud edges in front of the sun glow.
    float facing = max(dot(dir, LightDir), 0.0);
    float phase = 0.85 + 0.5 * pow(facing, 6.0) + 1.1 * pow(facing, 48.0);
    vec2 side = vec2(dir.x < 0.0 ? -1.0 : 1.0, dir.z < 0.0 ? -1.0 : 1.0);
    vec2 inv = side / (abs(dir.xz) + 1e-6);
    int samples = 0, cloudy = 0;
    float lit = 1.0;
    for (int i = 0; i < 320 && samples < Steps && t < end && through > 0.02; i++) {
        vec3 p = Camera + dir * t;
        ivec2 square = ivec2(floor(p.xz / 128.0));
        vec2 to = ((vec2(square) + max(side, 0.0)) * 128.0 - p.xz) * inv;
        float leave = t + max(min(to.x, to.y), 0.0) + 0.25;
        vec2 r = texelFetch(Coarse, square & 63, 0).rg;
        float enter = t;
        if (p.y < r.x) enter = dir.y > 0.0 ? t + (r.x - p.y) / dir.y + 0.05 : 1e9;
        else if (p.y > r.y) enter = dir.y < 0.0 ? t + (r.y - p.y) / dir.y + 0.05 : 1e9;
        if (r.x >= r.y || enter > leave) { t = leave; fresh = true; continue; }
        if (enter > t) { t = enter; fresh = true; continue; }

        // Longer steps farther away, and longer still for a ray that has used up many: one that skims a deck has to get
        // to its far end, or the deck would stop in the middle.
        float used = float(samples) / float(Steps);
        float dt = max(4.0, t * 0.009) * 96.0 / float(Steps) * (1.0 + 7.0 * used * used);
        if (fresh) { t += dt * jitter; fresh = false; p = Camera + dir * t; if (t >= end) break; }
        samples++;
        vec4 m; float high;
        float s = body(p, m, high, true);
        if (s > 0.0) s = fray(p, s, high, t, m);
        if (s > 0.0) {
            dt = min(dt, end - t);
            float gone = 1.0 - exp(-THICK * min(s / 7.0, 1.0) * dt);
            float dark = mix(m.a, 1.0, high * high);
            // Light changes slowly along a ray: every other cloudy sample keeps the last one's.
            if ((Tune & 2) == 0 || (cloudy++ & 1) == 0) {
                int n = LightSteps;
                if ((Tune & 1) != 0 && t > 1200.0) n -= 2;
                if ((Tune & 4) != 0 && through < 0.35) n -= 1;
                lit = shade(p, jitter, max(n, 2));
            }
            vec3 c = LightColor * lit * phase * mix(dark, 1.0, 0.35) + SkyColor * dark * (0.55 + 0.45 * high);
            light += through * gone * c;
            seen += through * gone * t;
            through *= 1.0 - gone;
            t += dt;
        } else t += max(dt, -s * 0.6);
    }
    float cover = 1.0 - through, dist = FAR_AWAY;
    cloud = vec4(0.0);
    if (cover > 0.003) {
        dist = seen / cover;
        vec3 c = Pack == 1 ? light / cover : 1.0 - exp(-1.9 * light / cover);
        if (through <= 0.02) cover = 1.0;
        float share = dist / Range;
        float haze = 0.75 * smoothstep(0.15, 0.95, share);
        // The fog colour doesn't match a pack's sky: there, far clouds let the sky through instead.
        if (Pack == 1) cover *= 1.0 - haze;
        else c = mix(c, HazeColor, haze);
        cover *= 1.0 - smoothstep(0.75, 1.0, share);
        cloud = vec4(c * cover, cover);
    }
    place = vec2(scene, dist);
}
