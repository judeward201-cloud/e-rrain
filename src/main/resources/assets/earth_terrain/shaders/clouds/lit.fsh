#version 330

// Smoke and rain curtains with a shader pack: shares of sunlight, sky light and glow (times a) in the pack's colours. See PackPaint.
uniform sampler2D Picture;
uniform sampler2D Lit;
uniform sampler2D Shaded;

in vec2 uv;
out vec4 color;

void main() {
    vec4 p = texelFetch(Picture, ivec2(gl_FragCoord.xy), 0);
    if (p.a < 0.003) discard;
    color = vec4(texture(Lit, uv).rgb * p.r + texture(Shaded, uv).rgb * p.g + vec3(1.0, 0.35, 0.08) * p.b, p.a);
}
