package com.earthterrain.weather.core;

/**
 * How falling rain and snow look (G2.3.1.3), as plain maths for the client renderer: the slant in the wind, how much
 * heavier and darker it gets in a storm, when a player is above the cloud deck, and how strong a distant rain curtain
 * under a cloud is.
 */
public final class PrecipLook {
    /** Fall speeds, blocks (m) per second: rain ~8, snow ~1.5. */
    public static final double RAIN_FALL = 8, SNOW_FALL = 1.5;
    /** Most sideways drift per block of fall: rain stays steeper than snow. */
    static final double MAX_RAIN_SLANT = 1.2, MAX_SNOW_SLANT = 2.5;
    /** Curtains are not drawn nearer than this (the near rain is), and fade out by the far distance. */
    public static final double CURTAIN_NEAR = 96, CURTAIN_FULL = 220;

    private PrecipLook() {}

    /**
     * Sideways drift per block fallen, {dx, dz}: the wind carries the drops, so the top of a streak lies upwind.
     * A vertex at height y above the camera moves by -slant * y.
     */
    public static double[] slant(double windU, double windV, boolean snow) {
        double fall = snow ? SNOW_FALL : RAIN_FALL, max = snow ? MAX_SNOW_SLANT : MAX_RAIN_SLANT;
        double sx = windU / fall, sz = windV / fall, len = Math.hypot(sx, sz);
        if (len > max) { sx *= max / len; sz *= max / len; }
        return new double[] {sx, sz};
    }

    /** How opaque near rain or snow is: heavier with more precipitation and in storms, 0..1. */
    public static float alpha(float base, float precip, float storm) {
        return (float) Math.min(1, base * (0.75 + 0.35 * Math.min(1, precip) + 0.55 * storm));
    }

    /** Brightness of rain streaks, 1 = white: storm rain is dark grey. */
    public static float shade(float storm) {
        return 1 - 0.5f * clamp(storm);
    }

    /** How fast the rain texture scrolls compared with vanilla: faster in storms. */
    public static float speed(float storm) {
        return 1 + 0.8f * clamp(storm);
    }

    /**
     * Share of rain or snow hidden because the camera is above the cloud it falls from, 0..1.
     * {@code y} is the camera height above the deck base; {@code top} the cloud top there (0 = no cloud).
     */
    public static float aboveDeck(double y, double top) {
        double over = y - Math.max(0, top);
        return (float) clamp((over + 4) / 12);
    }

    /**
     * Strength of the rain curtain under a distant cloud, 0..1: needs rain and a cloud there, fades in past the near rain
     * and out towards the far distance.
     */
    public static float curtain(double rain, double dist, double far) {
        if (rain < 0.08 || dist < CURTAIN_NEAR || dist > far) return 0;
        double wet = Math.min(1, (rain - 0.08) / 0.6);
        double near = clamp((dist - CURTAIN_NEAR) / (CURTAIN_FULL - CURTAIN_NEAR));
        double out = clamp((far - dist) / (far * 0.35));
        return (float) (Math.sqrt(wet) * near * out);
    }

    static double clamp(double v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
}
