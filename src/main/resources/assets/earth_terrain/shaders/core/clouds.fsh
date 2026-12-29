#version 150

in float shade;
in vec3 viewPos;

uniform sampler2D DhDepthTex;
uniform vec4 ColorModulator;
uniform vec2 ScreenSize;
uniform vec3 HazeColor;
uniform float Range;
// Distant Horizons' depth: clip depth = x + y / distance; z: 1 if it runs 0..1; w: 0 = not there, 1 = forward, 2 = reversed.
uniform vec4 DhDepth;

// 1 with a shader pack: sunlight and sky light instead of a colour. Only set by CloudLayer.paintForPack.
uniform int Pack;
uniform mat4 ModelViewMat;

// Lightning inside the clouds: place in the view and radius, and how bright (0 = none).
uniform vec4 GlowPlace;
uniform float GlowBright;

out vec4 fragColor;

void main() {
    if (DhDepth.w > 0.5) {
        float d = texture(DhDepthTex, gl_FragCoord.xy / ScreenSize).r;
        bool sky = DhDepth.w > 1.5 ? d <= 0.0 : d >= 1.0;
        if (!sky) {
            float ndc = DhDepth.z > 0.5 ? d : d * 2.0 - 1.0;
            if (1.0 / gl_FragCoord.w > DhDepth.y / (ndc - DhDepth.x)) discard;
        }
    }
    float dist = length(viewPos) / Range;
    float alpha = 1.0 - smoothstep(0.8, 1.0, dist);
    if (alpha <= 0.0) discard;
    vec3 toGlow = (viewPos - GlowPlace.xyz) / max(GlowPlace.w, 1.0);
    float glow = GlowBright * exp(-1.2 * length(toGlow));
    if (Pack == 1) {
        // Sunlight falls on tops, half on sides and hardly on undersides; which one this is comes from the slope of the
        // face, as the mesh only knows its brightness. No haze: far clouds let the pack's sky through instead.
        vec3 n = normalize(cross(dFdx(viewPos), dFdy(viewPos)));
        float up = dot(n, normalize(ModelViewMat[1].xyz)) * (dot(n, viewPos) > 0.0 ? -1.0 : 1.0);
        float sun = up > 0.5 ? 1.0 : up < -0.5 ? 0.15 : 0.6;
        fragColor = vec4(sun * smoothstep(0.3, 0.95, shade), mix(0.3, 1.0, shade), glow, alpha * (1.0 - 0.7 * smoothstep(0.2, 0.95, dist)));
        return;
    }
    vec3 c = shade * ColorModulator.rgb;
    // Dark undersides are a little blue, like the sky they hang in.
    c *= mix(vec3(0.92, 0.97, 1.06), vec3(1.0), shade);
    c += (1.0 - exp(-glow)) * vec3(0.5, 0.57, 0.7);
    c = mix(c, HazeColor, 0.7 * smoothstep(0.2, 0.95, dist));
    fragColor = vec4(c, alpha);
}
