package com.earthterrain.weather.core;

/** Where a rainbow stands and when there can be one. The rain and the sun on it are looked up in march.fsh. */
public final class Rainbow {
    /** Degrees from the point opposite the sun: the bow from violet to red, and the faint second one from red to violet. */
    public static final float VIOLET = 40.2f, RED = 42.6f, RED_2 = 50.2f, VIOLET_2 = 53.8f;

    private Rainbow() {}

    /**
     * How strong it may be, 0..1, for the sine of the sun's height: none by night, none once the sun is so high that the
     * whole bow lies under the horizon.
     */
    public static float strength(double sun) {
        double high = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, sun))));
        return (float) (step(-1, 3, high) * (1 - step(34, RED, high)));
    }

    private static double step(double a, double b, double v) {
        double t = Math.max(0, Math.min(1, (v - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }
}
