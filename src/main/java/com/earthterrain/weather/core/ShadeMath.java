package com.earthterrain.weather.core;

/**
 * Plain numbers of the cloud shadows. {@code shade.fsh} and {@code shadow.fsh} do {@link #landing}, {@link #reference}, {@link #factor} and
 * {@link #covered} for every pixel: what is worked out here and there must match.
 */
public final class ShadeMath {
    /** Light patches under a broken deck get at most this much brighter: the game has darkened the whole view already. */
    public static final float BRIGHTEST = 1.12f;

    private ShadeMath() {}

    static float smooth(float from, float to, float v) {
        float t = Math.max(0, Math.min(1, (v - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    /** How strong shadows are for a sun this high (sine). A low one makes endless shadows: none below 8 degrees, all from 17 on. */
    public static float strength(float sunHeight) {
        return smooth(0.14f, 0.3f, sunHeight);
    }

    /** 1 for the sun, 0 for the moon, by the colour of the light. By night places lit by torches would go dark in a shadow, so the moon makes none. */
    public static float day(float[] light) {
        return smooth(0.25f, 0.6f, light[0]);
    }

    /**
     * What is left of the picture's brightness where no sun comes through: only the light of the sky, which is bluer. Per colour, as the
     * picture holds it (gamma 2.2).
     */
    public static float[] floor(float[] sun, float[] sky) {
        float[] f = new float[3];
        for (int i = 0; i < 3; i++) f[i] = (float) Math.max(0.45, Math.pow(sky[i] / (sky[i] + sun[i]), 1 / 2.2));
        return f;
    }

    /** Where the light that reaches (x, y, z) went through the height {@code plane}: x and z. {@code dir} points to the light. */
    public static double[] landing(double x, double y, double z, double plane, float[] dir) {
        double t = (plane - y) / dir[1];
        return new double[] {x + dir[0] * t, z + dir[2] * t};
    }

    /**
     * The light the game's own darkening stands for, by the clouds within about 500 blocks of the player: all of it unless the sky is closed.
     * The light alone can't tell: a thin closed deck lets through as much as a sky half open.
     *
     * @param average share of the sun that gets through there
     * @param closed share of the sky that is cloud
     */
    public static float reference(float average, float closed) {
        return 1 + (average - 1) * smooth(0.75f, 0.95f, closed);
    }

    /** What to multiply one colour of the picture with. {@code through}: the share of the sun that gets through the clouds. */
    public static float factor(float through, float reference, float floor) {
        return Math.min(BRIGHTEST, (floor + (1 - floor) * through) / (floor + (1 - floor) * reference));
    }

    /** 0 in the open, 1 with something solid above: {@code below} is how far below the highest solid thing of its column a place lies. */
    public static float covered(float below) {
        // Half a block is still the step of a stair in the open; a ceiling is a whole one below.
        return smooth(0.55f, 0.95f, below);
    }
}
