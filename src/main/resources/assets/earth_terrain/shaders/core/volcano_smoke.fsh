#version 150

in vec2 uv;
in vec4 color;
in float high;

uniform sampler2D PuffTex;
uniform sampler2D DhDepthTex;
uniform vec2 ScreenSize;
// Distant Horizons' depth, as in clouds.fsh.
uniform vec4 DhDepth;
// The depth of everything else, water too: clip depth = x + y / distance.
uniform sampler2D NowDepth;
uniform vec2 GameDepth;
uniform mat4 ProjMat;

out vec4 fragColor;

void main() {
    vec4 puff = texture(PuffTex, uv);
    // Soft where it meets the floor of the crater: a flat picture going into the lake ended in a straight line.
    float alpha = puff.a * color.a * smoothstep(-2.0, 12.0, high);
    if (alpha < 0.004) discard;
    // Soft wherever it meets the ground, water or a slope: over half the puff's radius.
    float here = 1.0 / gl_FragCoord.w, blocks = 2.0 * here / (ScreenSize.y * ProjMat[1][1]);
    float soft = clamp(blocks / max(length(dFdy(uv)), 1e-5) * 0.25, 1.0, 60.0);
    float now = texelFetch(NowDepth, ivec2(gl_FragCoord.xy), 0).r;
    if (now < 1.0) alpha *= smoothstep(0.0, soft, GameDepth.y / (now * 2.0 - 1.0 - GameDepth.x) - here);
    if (DhDepth.w > 0.5) {
        float d = texture(DhDepthTex, gl_FragCoord.xy / ScreenSize).r;
        bool sky = DhDepth.w > 1.5 ? d <= 0.0 : d >= 1.0;
        if (!sky) {
            float ndc = DhDepth.z > 0.5 ? d : d * 2.0 - 1.0;
            alpha *= smoothstep(0.0, soft, DhDepth.y / (ndc - DhDepth.x) - here);
        }
    }
    if (alpha < 0.004) discard;
    fragColor = vec4(puff.rgb * color.rgb, alpha);
}
