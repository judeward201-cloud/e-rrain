#version 330

// The shadows of the clouds on the land: half of what to multiply the picture with. The same maths as in ShadeMath.
uniform sampler2D Shadow;
uniform sampler2D SceneDepth; // before water and glass
uniform sampler2D NowDepth;
uniform sampler2D DhDepthTex;
uniform sampler2D Cover;
uniform int HasCover;
uniform vec2 GameDepth;
uniform vec4 DhDepth;
uniform mat4 FromClip;
uniform vec4 ClipW;
uniform vec3 Camera; // in the clouds' pattern, y above RefY
uniform vec3 Eye;    // in the cover map (x and z modulo 256), y in the world
uniform vec3 LightDir;
uniform vec3 Floor;  // what is left without any sun
uniform float Strength;
uniform vec2 Fog;
uniform float Around; // the level of the shadow map that averages about 500 blocks
uniform int Part;    // 1: everything, 2: only what covers something solid by now, as water does

in vec2 uv;
out vec4 color;

const float SPAN = 8192.0, FAR_AWAY = 1e5, BRIGHTEST = 1.12;

float height(ivec2 at) {
    return texelFetch(Cover, at & 255, 0).r;
}

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    float now = texelFetch(NowDepth, px, 0).r;
    if (Part == 2 && now >= texelFetch(SceneDepth, px, 0).r) discard;
    float dist = FAR_AWAY, fog = 0.0;
    if (now < 1.0) {
        dist = GameDepth.y / (now * 2.0 - 1.0 - GameDepth.x);
        if (dist < 0.3) discard; // the hand
        fog = clamp((dist - Fog.x) / (Fog.y - Fog.x), 0.0, 1.0);
    }
    if (DhDepth.w > 0.5) {
        float e = texelFetch(DhDepthTex, px, 0).r;
        if (DhDepth.w > 1.5 ? e > 0.0 : e < 1.0) {
            float d = DhDepth.y / ((DhDepth.z > 0.5 ? e : e * 2.0 - 1.0) - DhDepth.x);
            if (d < dist) { dist = d; fog = 0.0; }
        }
    }
    if (dist >= FAR_AWAY) discard;
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 a = FromClip * vec4(ndc, -1.0, 1.0), b = FromClip * vec4(ndc, 0.9, 1.0);
    vec3 dir = normalize(b.xyz / b.w - a.xyz / a.w);
    dist /= dot(ClipW.xyz, dir);
    vec3 away = dir * dist;

    float k = Strength * (1.0 - fog);
    // Haze lies before far land and has no shade in it; the clouds' map ends at 4,096 blocks.
    k *= 1.0 - 0.5 * smoothstep(800.0, 3600.0, dist);
    vec2 at = away.xz - LightDir.xz / LightDir.y * (Camera.y + away.y);
    k *= 1.0 - smoothstep(3200.0, 3900.0, max(length(away.xz), length(at)));

    float beside = max(abs(away.x), abs(away.z));
    if (HasCover == 1 && beside < 110.0) {
        // The lowest of the four columns round the place: a wall belongs to the open air before it.
        vec2 c = Eye.xz + away.xz - 0.5;
        ivec2 i = ivec2(floor(c));
        float top = min(min(height(i), height(i + ivec2(1, 0))), min(height(i + ivec2(0, 1)), height(i + ivec2(1, 1))));
        k *= 1.0 - smoothstep(0.55, 0.95, top - Eye.y - away.y) * (1.0 - smoothstep(96.0, 110.0, beside));
    }
    if (k < 0.004) discard;

    vec2 s = textureLod(Shadow, (Camera.xz + at) / SPAN, 0.0).rg;
    // Summits over the clouds are in the sun.
    float through = mix(s.r, 1.0, smoothstep(-10.0, 40.0, Camera.y + away.y - s.g));
    vec3 average = textureLod(Shadow, (Camera.xz - LightDir.xz / LightDir.y * Camera.y) / SPAN, Around).rgb;
    float reference = mix(1.0, average.r, smoothstep(0.75, 0.95, average.b));
    vec3 f = min(vec3(BRIGHTEST), (Floor + (1.0 - Floor) * through) / (Floor + (1.0 - Floor) * reference));
    // Water lets the land below through, which has its shade already.
    if (Part == 2) k *= 0.7;
    color = vec4(mix(vec3(1.0), f, k) * 0.5, 1.0);
}
