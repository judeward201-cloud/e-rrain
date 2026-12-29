package com.earthterrain.hazard.core;

/**
 * How strong a simulated storm is for each hazard, 0 to 1, from the instability of the air and the precipitation (0 to 2). Set by a year of weather at three places
 * (StormYears, test code): while it thunders the instability is over 8.8 half of the time, over 10.5 a tenth, over 13 a hundredth.
 */
public final class StormPower {
    private StormPower() {}

    /** Lightning: 0 where thunder starts (instability 8, precipitation 0.5), 1 in the strongest storms. */
    public static double lightning(double instability, double precip) {
        return clamp((instability - 8) / 4) * clamp(precip);
    }

    /** The simulation calls most thunderstorms hail clouds; from those with less instability than this the stones melt on the way down. */
    public static final double HAIL_LANDS = 9;

    /** Size of the hail: the updraught (instability) holds the stones up while they grow; heavier rain brings more of them. 0 if none reaches the ground, else at least 0.1. */
    public static double hail(double instability, double precip) {
        return instability <= HAIL_LANDS ? 0 : Math.max(0.1, clamp((instability - HAIL_LANDS) / 3) * clamp(0.4 + 0.6 * precip));
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }
}
