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
// The rain map (see map.fsh), samples along a ray (0: no veils) and the highest place it falls from.
uniform sampler2D Rain;
uniform int RainSteps;
// Under a roof or in a cave no rain or fog hangs close by: strength, and blocks around the eye that stay clear.
uniform vec2 Open;
// Rainbow: how strong it may be, and its edges in degrees from the point opposite the sun (see Rainbow).
uniform float Bow;
uniform vec4 BowAt;
uniform float RainTop;
// Blocks sideways per block down, and how far the streaks have fallen, 0..1 of their pattern.
uniform vec2 Slant;
uniform float Fallen;
// The fog map, pieces a ray is cut into (0: no fog) and the highest place it reaches.
uniform sampler2D Fog;
uniform int FogSteps;
uniform float FogTop;
// How far its waves have changed, 0..1 of their pattern. All patterns repeat a whole number of times in SPAN, else they jump where Camera wraps around.
uniform float Drift;

// Lightning inside the clouds: place from the camera and radius, and how bright. See StormLight.
uniform int Glows;
uniform vec4 GlowPlace[4];
uniform float GlowBright[4];

layout(location = 0) out vec4 cloud;  // colour times cover, cover
layout(location = 1) out vec2 place;  // distance the ray ended at, and the cloud's
layout(location = 2) out vec4 rain;   // the veils of rain, to go over the cloud: colour times cover, cover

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

const vec3 GLOW = vec3(0.72, 0.82, 1.0);

// Light of the glows at a place, seen from the camera; flatter than it is wide, as the light spreads along the deck.
float glow(vec3 from) {
    float sum = 0.0;
    for (int i = 0; i < Glows; i++) {
        vec3 d = (from - GlowPlace[i].xyz) * vec3(1.0, 1.35, 1.0) / GlowPlace[i].w;
        // With a long tail: a flash lights a whole tower, brightest at its heart.
        sum += GlowBright[i] * exp(-1.2 * length(d));
    }
    return sum;
}

// The same in a cloud: what lies between shades it, so billows and folds show up.
float glowInCloud(vec3 p, vec3 from, float s) {
    float g = glow(from);
    if (g < 0.004) return 0.0;
    vec4 m; float high;
    vec3 to = GlowPlace[0].xyz - from;
    float deeper = body(p + to / max(length(to), 1.0) * 45.0, m, high, true);
    return g * mix(1.25, 0.4, smoothstep(-20.0, 45.0, deeper - s));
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

// Colours of the bow, x from its red edge (0) to its violet one (1).
vec3 spectrum(float x) {
    vec4 d = (vec4(x) - vec4(0.14, 0.45, 0.8, 1.02)) / vec4(0.2, 0.2, 0.2, 0.12);
    vec4 e = exp(-d * d);
    return vec3(e.x + 0.3 * e.w, e.y, e.z + 0.3 * e.w) * step(-0.4, x) * step(x, 1.4);
}

// Rain is thin fog, summed apart from the clouds: inside their march it would fill the empty air that rays skip.
// Behind a cloud (cover and distance) only what the cloud lets through counts, so the sum goes over the cloud either way.
vec4 veil(vec3 dir, float end, float jitter, float cover, float dist) {
    float from = 0.0, to = end;
    if (Camera.y > RainTop) {
        if (dir.y >= 0.0) return vec4(0.0);
        from = (RainTop - Camera.y) / dir.y;
    } else if (dir.y > 0.0) to = min(to, (RainTop - Camera.y) / dir.y);
    if (to <= from) return vec4(0.0);
    float depth = 0.0, far = 0.0, weight = 0.0, bow = 0.0;
    float angle = Bow > 0.0 ? degrees(acos(clamp(-dot(dir, LightDir), -1.0, 1.0))) : 180.0;
    bool inBow = angle < BowAt.w + 1.5;
    vec3 light = vec3(0.0);
    for (int i = 0; i < RainSteps; i++) {
        // Closer together near the camera.
        float u = (float(i) + jitter) / float(RainSteps), t = from + (to - from) * u * sqrt(u);
        float dt = (to - from) * 1.5 * sqrt(u) / float(RainSteps);
        vec3 p = Camera + dir * t;
        // Slanting, right at the usual height of the ground; the edge of a shower is ragged.
        vec2 at = p.xz + Slant * (p.y + 200.0) + (textureLod(Noise, vec3(p.x, p.y * 0.12, p.z) * 12.0 / SPAN, 0.0).ba - 0.5) * 220.0;
        vec4 r = textureLod(Rain, at / SPAN, 0.0);
        float thick = r.r * dt * (1.0 - smoothstep(-6.0, 40.0, p.y - r.b)) * (1.0 - smoothstep(0.75, 1.0, t / Range));
        // A pack thickens the air near by itself.
        if (Pack == 1) thick *= smoothstep(20.0, 200.0, t);
        thick *= Open.x * smoothstep(Open.y * 0.6, Open.y + 0.1, t);
        if (thick <= 0.0) continue;
        float w = exp(-depth) * (1.0 - exp(-thick)) * (t > dist ? 1.0 - cover : 1.0);
        depth += thick;
        vec3 c = SkyColor * mix(r.a, 1.0, 0.35) * 0.56 + LightColor * r.a * 0.14;
        c *= 1.0 + 0.7 * r.g;
        // Rain near a glow carries its light, more faintly.
        if (Glows > 0) c += (Pack == 1 ? vec3(0.0, 0.0, 1.0) : GLOW) * 0.35 * glow(dir * t);
        light += w * c;
        far += w * t;
        weight += w;
        if (inBow) {
            // Only rain that the sun reaches under or between the clouds: look where its ray goes through the deck.
            float up = max(r.b - p.y, 0.0) + 30.0;
            vec4 m = textureLod(Map, (p.xz + LightDir.xz / LightDir.y * up) / SPAN, 0.0);
            bow += w * (1.0 - r.g) * exp(-m.g * 0.03); // r.g: snow makes none
        }
    }
    if (weight < 0.002) return vec4(0.0);
    far /= weight;
    light /= weight;
    // Streaks where most of the rain is: long, falling, not close by, where the drops themselves are seen.
    vec3 p = Camera + dir * far;
    p.xz += Slant * (p.y + 200.0);
    float n = textureLod(Noise, vec3(p.x * 20.0 / SPAN, p.y / 5200.0 + Fallen, p.z * 20.0 / SPAN), 0.0).b * 0.6 + textureLod(Noise, vec3(p.x * 55.0 / SPAN, p.y / 2600.0 + Fallen * 2.0, p.z * 55.0 / SPAN), 0.0).a * 0.4;
    n = clamp((n - 0.5) * 2.6, -1.0, 1.0) * smoothstep(100.0, 400.0, far) * (1.0 - 0.7 * smoothstep(2500.0, 4000.0, far));
    float a = 1.0 - pow(1.0 - min(weight, 0.999), 1.0 + 0.75 * n);
    // Thick rain hides everything either way: there the streaks show as lighter and darker rain. Lighter toward the ground.
    light *= (1.0 - 0.16 * n) * mix(1.0, 1.22, smoothstep(0.0, 250.0, -p.y));
    if (Pack == 0) light = mix(1.0 - exp(-1.9 * light), HazeColor, 0.75 * smoothstep(0.15, 0.95, far / Range));
    vec3 shine = vec3(0.0);
    if (bow > 0.0) {
        shine = spectrum((BowAt.y - angle) / (BowAt.y - BowAt.x)) + 0.3 * spectrum((angle - BowAt.z) / (BowAt.w - BowAt.z));
        // Inside the bow the sky is a little brighter.
        shine += 0.1 * (1.0 - smoothstep(BowAt.x - 6.0, BowAt.x + 1.0, angle));
        shine *= Bow * 0.42 * LightColor * bow * (1.0 - 0.6 * smoothstep(0.3, 0.9, far / Range));
    }
    return vec4(light * a + shine, a);
}

// Fog under a height h below its top, summed up from far down: full in the depth, thinning over the last blocks.
float under(float h, float edge) {
    float a = clamp(h, 0.0, edge);
    return a * a / (2.0 * edge) + max(h - edge, 0.0);
}

// Fog that lies on the land. In each piece of the ray the sum over height is exact, so a thin sheet seen from a summit
// needs no fine steps.
vec4 mist(vec3 dir, float end, float cover, float dist) {
    float from = 0.0, to = min(end, Range), top = FogTop + 14.0;
    if (Camera.y > top) {
        if (dir.y >= 0.0) return vec4(0.0);
        from = (top - Camera.y) / dir.y;
    } else if (dir.y > 0.0) to = min(to, (top - Camera.y) / dir.y);
    if (to <= from) return vec4(0.0);
    float through = 1.0, far = 0.0, deep = 0.0;
    float t0 = from;
    for (int i = 0; i < FogSteps; i++) {
        float u = float(i + 1) / float(FogSteps), t1 = from + (to - from) * u * u, dt = t1 - t0, t = 0.5 * (t0 + t1);
        vec3 p = Camera + dir * t;
        vec2 f = textureLod(Fog, p.xz / SPAN, 0.0).rg;
        if (f.r > 0.0) {
            // Its top is wavy, close by in small waves too.
            vec4 n = textureLod(Noise, vec3(p.x * 13.0 / SPAN, Drift, p.z * 13.0 / SPAN), 0.0);
            f.g += (n.b - 0.5) * 34.0 + (textureLod(Noise, vec3(p.x * 48.0 / SPAN, Drift * 2.0, p.z * 48.0 / SPAN), 0.0).b - 0.5) * 14.0 * (1.0 - smoothstep(60.0, 300.0, dt));
            float h0 = f.g - (Camera.y + dir.y * t0), h1 = f.g - (Camera.y + dir.y * t1), edge = 16.0;
            float part = abs(h1 - h0) > 0.05 ? (under(h1, edge) - under(h0, edge)) / (h1 - h0) : clamp(h0 / edge, 0.0, 1.0);
            float gone = 1.0 - exp(-f.r * Open.x * smoothstep(Open.y * 0.6, Open.y + 0.1, t) * dt * max(part, 0.0) * (1.0 - smoothstep(0.75, 1.0, t / Range)));
            float w = through * gone * (t > dist ? 1.0 - cover : 1.0);
            far += w * t;
            deep += w * clamp((f.g - max(p.y, f.g - 60.0)) / 60.0, 0.0, 1.0);
            through *= 1.0 - gone;
        }
        t0 = t1;
    }
    float a = 1.0 - through;
    if (a < 0.002) return vec4(0.0);
    far /= a;
    // Pale from the sky above it, warm toward a low sun.
    float facing = max(dot(dir, LightDir), 0.0);
    vec3 c = SkyColor * mix(0.78, 0.58, deep / a) + LightColor * (0.2 + 0.4 * pow(facing, 6.0)) * mix(1.0, 0.55, deep / a);
    if (Camera.y > top) {
        // Seen from above: the side of a wave toward the light is brighter, the troughs darker.
        vec3 p = Camera + dir * far;
        vec2 to = LightDir.xz / max(length(LightDir.xz), 0.01) * 40.0;
        float here = textureLod(Noise, vec3(p.x * 13.0 / SPAN, Drift, p.z * 13.0 / SPAN), 0.0).b, next = textureLod(Noise, vec3((p.x + to.x) * 13.0 / SPAN, Drift, (p.z + to.y) * 13.0 / SPAN), 0.0).b;
        c *= clamp(1.0 + 1.6 * (here - next) + 0.7 * (here - 0.5), 0.7, 1.25);
    }
    if (Pack == 0) c = mix(1.0 - exp(-1.9 * c), HazeColor, 0.75 * smoothstep(0.15, 0.95, far / Range));
    return vec4(c * a, a);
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
            if (Glows > 0) {
                float g = glowInCloud(p, dir * t, s);
                c += Pack == 1 ? vec3(0.0, 0.0, g) : g * GLOW;
            }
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
    rain = RainSteps == 0 ? vec4(0.0) : veil(dir, end, jitter, cloud.a, dist);
    // The fog lies lower and mostly nearer than the rain.
    if (FogSteps > 0) {
        vec4 low = mist(dir, end, cloud.a, dist);
        rain = low + rain * (1.0 - low.a);
    }
}
