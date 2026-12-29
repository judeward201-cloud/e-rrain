#version 330

// The made-up land WeatherView draws the weather over: hills, a lake at Y 63 and a plain sky, with the game's depth.
uniform mat4 FromClip;
uniform mat4 ToClip;
uniform vec3 Eye;
uniform vec3 LightDir;
uniform vec3 LightColor;
uniform vec3 SkyColor;
uniform vec3 HazeColor;
uniform vec3 TopColor;
uniform float Snow;
// 1: only the water, drawn later than the first half of the clouds, as the game does.
uniform int Water;
uniform float Sight;

in vec2 uv;
out vec4 color;

float hash(vec2 p) {
    p = fract(p * vec2(0.1031, 0.1137) + 0.317);
    p += dot(p, p.yx + 33.33);
    return fract((p.x + p.y) * p.x * 7.13);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

float ground(vec2 p) {
    float h = 0.0, a = 1.0;
    vec2 q = p / 620.0 + 3.7;
    for (int i = 0; i < 6; i++) {
        h += a * (noise(q) - 0.5);
        q = mat2(1.6, 1.2, -1.2, 1.6) * q;
        a *= 0.46;
    }
    float far = smoothstep(2600.0, 3800.0, length(p));
    // The camera's place is flat, 78 high.
    return mix(78.0, 78.0 + 85.0 * h + far * (90.0 + 160.0 * h), smoothstep(30.0, 260.0, length(p)));
}

void main() {
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 a = FromClip * vec4(ndc, -1.0, 1.0), b = FromClip * vec4(ndc, 0.9, 1.0);
    vec3 dir = normalize(b.xyz / b.w - a.xyz / a.w);
    float t = 0.5;
    bool hit = false;
    vec3 c;
    if (Water == 1) {
        t = (63.0 - Eye.y) / dir.y;
        if (t < 0.0 || t > 7000.0) discard;
        vec3 p = Eye + dir * t;
        c = mix(vec3(0.05, 0.12, 0.2) * (SkyColor + LightColor * 0.4), HazeColor, 0.25 + 0.5 * pow(1.0 - abs(dir.y), 5.0));
        color = vec4(mix(c, HazeColor, smoothstep(1500.0, 7000.0, t)), 0.8);
    } else {
        for (int i = 0; i < 420 && t < 7000.0; i++) {
            vec3 p = Eye + dir * t;
            float over = p.y - ground(p.xz);
            if (over < 0.002 * t) { hit = true; break; }
            if (dir.y > 0.0 && p.y > 420.0) break;
            t += max(over * 0.45, 0.004 * t + 0.05);
        }
        if (!hit && Water == 2) discard;
        if (!hit) {
            c = mix(HazeColor, TopColor, smoothstep(0.0, 0.45, dir.y));
            c += LightColor * 1.5 * smoothstep(0.9993, 0.9996, dot(dir, LightDir));
            color = vec4(c, 1.0);
            gl_FragDepth = 1.0;
            return;
        }
        vec3 p = Eye + dir * t;
        float e = max(1.0, t * 0.004), h = ground(p.xz);
        vec3 n = normalize(vec3(h - ground(p.xz + vec2(e, 0)), e, h - ground(p.xz + vec2(0, e))));
        vec3 soil = mix(vec3(0.27, 0.33, 0.17), vec3(0.36, 0.35, 0.32), smoothstep(0.25, 0.5, 1.0 - n.y));
        soil *= 0.85 + 0.3 * noise(floor(p.xz / 4.0));
        // Trees, as dark dots.
        soil *= 1.0 - 0.45 * step(0.78, noise(floor(p.xz / 6.0) * 1.7)) * step(0.8, n.y);
        soil = mix(soil, vec3(0.75, 0.8, 0.86), Snow * smoothstep(0.55, 0.8, n.y));
        c = soil * (SkyColor * 0.75 + LightColor * 0.75 * max(dot(n, LightDir), 0.0));
        c = mix(c, HazeColor, 0.8 * smoothstep(1200.0, 7000.0, t));
        c = mix(c, HazeColor, smoothstep(0.1 * Sight, Sight, t)); // the game's fog
        color = vec4(c, 1.0);
    }
    vec4 clip = ToClip * vec4(dir * t, 1.0);
    gl_FragDepth = clamp(clip.z / clip.w * 0.5 + 0.5, 0.0, 1.0);
}
