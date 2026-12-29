#version 330

// Distant rain with a shader pack on, for the picture in PackPaint.
uniform sampler2D DhDepthTex;
uniform vec4 DhDepth;
uniform float Bright;

in vec4 shade;
out vec4 color;

void main() {
    if (DhDepth.w > 0.5) {
        float d = texelFetch(DhDepthTex, ivec2(gl_FragCoord.xy), 0).r;
        if ((DhDepth.w > 1.5 ? d > 0.0 : d < 1.0) && 1.0 / gl_FragCoord.w > DhDepth.y / ((DhDepth.z > 0.5 ? d : d * 2.0 - 1.0) - DhDepth.x)) discard;
    }
    color = vec4(0.0, Bright * shade.r, 0.0, shade.a);
}
