#version 330

// With a shader pack, before the clouds: the grey its sky is missing, mist, and the inside of a pyroclastic cloud. See PackPaint.
uniform sampler2D NowDepth;
uniform sampler2D DhDepthTex;
uniform sampler2D Shaded; // what the pack makes of a cloud's underside
uniform vec2 GameDepth;
uniform vec4 DhDepth;
uniform mat4 FromClip;
uniform vec4 ClipW;
uniform vec2 Sky; // how much grey, how bright
uniform float Mist;
uniform float Ash;

in vec2 uv;
out vec4 color;

const float FAR_AWAY = 1e5;

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    vec2 ndc = uv * 2.0 - 1.0;
    vec4 a = FromClip * vec4(ndc, -1.0, 1.0), b = FromClip * vec4(ndc, 0.9, 1.0);
    float perRay = dot(ClipW.xyz, normalize(b.xyz / b.w - a.xyz / a.w));
    float now = texelFetch(NowDepth, px, 0).r, dist = FAR_AWAY;
    if (now < 1.0) dist = GameDepth.y / (now * 2.0 - 1.0 - GameDepth.x);
    if (DhDepth.w > 0.5) {
        float e = texelFetch(DhDepthTex, px, 0).r;
        if (DhDepth.w > 1.5 ? e > 0.0 : e < 1.0) dist = min(dist, DhDepth.y / ((DhDepth.z > 0.5 ? e : e * 2.0 - 1.0) - DhDepth.x));
    }
    bool sky = dist >= FAR_AWAY;
    dist = min(dist / perRay, FAR_AWAY);

    vec3 under = texture(Shaded, uv).rgb;
    color = sky ? vec4(under * Sky.y, 1.0) * Sky.x : vec4(0.0);
    // As thick as the veil of nested boxes without a pack: twelve, four blocks apart.
    float mist = 1.0 - pow(1.0 - 0.32 * Mist, min(dist, 48.0) / 4.0);
    color = color * (1.0 - mist) + vec4(under, 1.0) * mist;
    float ash = 1.0 - exp(-0.4 * Ash * dist);
    color = color * (1.0 - ash) + vec4(under * vec3(0.36, 0.33, 0.30), 1.0) * ash;
    if (color.a < 0.002) discard;
}
