package com.earthterrain.slide.core;

/**
 * Water a slope's ground holds (G4.3.2), in mm of rain. Rain and melting snow go in, and it drains away a share at a time, so a wet week counts
 * for more than one shower and any stretch of steady weather is worked out in one go: nothing has to run while nobody is near.
 */
public final class SoilWater {
    private SoilWater() {}

    /** Days in which two thirds of the water drain away, and the most the ground takes up in a day (mm): the rest runs off. */
    public static final double DRAINS = 3, SOAKS = 260;

    /**
     * Water after {@code days} of steady weather.
     *
     * @param mm      water at the start
     * @param rainDay mm of rain a day
     * @param meltDay mm of water a day out of melting snow (1 cm of snow gives about 1 mm)
     */
    public static double after(double mm, double rainDay, double meltDay, double days) {
        double keep = Math.exp(-Math.max(0, days) / DRAINS), in = Math.min(SOAKS, Math.max(0, rainDay) + Math.max(0, meltDay));
        return mm * keep + in * DRAINS * (1 - keep);
    }
}
