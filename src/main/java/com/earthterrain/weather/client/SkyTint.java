package com.earthterrain.weather.client;

/**
 * Plain math for the weather sky (G2.3.1.2): how grey and dark the sky, horizon and fog get from the local cloud cover,
 * storm strength and mist. No Minecraft classes, so it is unit tested. The grey follows the sky light the clouds are lit
 * with ({@code VolumetricClouds.light}), so clouds fade into the same colour the sky turns.
 */
public final class SkyTint {
    private SkyTint() {}

    static float smooth(float a, float b, float v) {
        float t = Math.max(0, Math.min(1, (v - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** Share of the sky covered by grey, 0..1: nothing below 30% cover, almost all under full overcast. */
    public static float overcast(float cover, float storm) {
        return Math.min(1, 0.9f * smooth(0.3f, 1f, cover) + 0.1f * storm);
    }

    /** Storm strength 0..1 from instability and precipitation. */
    public static float storm(float instability, float precip) {
        return smooth(4, 12, instability) * smooth(0.1f, 0.7f, precip);
    }

    /** The overcast grey under a sky of light {@code sky} (rgb): greyed, darker under a storm, slightly blue. */
    public static float[] grey(float[] sky, float storm) {
        float l = (sky[0] + sky[1] + sky[2]) / 3 * 0.92f * (1 - 0.62f * storm);
        return new float[] {l * 0.96f, l * 0.98f, l * 1.05f};
    }

    /** Mixes {@code rgb} toward {@code to} by {@code t}, in place. */
    public static float[] mix(float[] rgb, float[] to, float t) {
        for (int i = 0; i < 3; i++) rgb[i] += (to[i] - rgb[i]) * t;
        return rgb;
    }
}
