package com.earthterrain.weather.core;

/** The push of the wind on one part of a ship (G2.6.2). Plain arithmetic, no Minecraft. */
public final class WindForce {
    private WindForce() {}

    /** Force per block of area at 1 block/s of air speed, for blocks of mass 1 (Sable's normal block). */
    public static final double DRAG = 0.07;
    /** One physics step never takes away more than this share of the speed difference, so the push cannot overshoot. */
    static final double MAX_SHARE = 0.1;

    /** Frontal area of a box (blocks²) seen along the horizontal direction (dirX, dirZ) (unit vector). */
    public static double area(double sizeX, double sizeY, double sizeZ, double dirX, double dirZ) {
        return (Math.abs(dirX) * sizeZ + Math.abs(dirZ) * sizeX) * sizeY;
    }

    /**
     * Impulse (mass × blocks/s) along the relative wind for one step.
     *
     * @param relSpeed speed of the air past the ship, blocks/s
     * @param area     frontal area of this part, blocks²
     * @param mass     the part's share of the ship's mass
     * @param exposure 0-1 from {@link WindExposure}
     * @param dt       length of the step, s
     */
    public static double impulse(double relSpeed, double area, double mass, double exposure, double factor, double dt) {
        double j = DRAG * factor * exposure * area * relSpeed * relSpeed * dt;
        return Math.min(j, MAX_SHARE * mass * relSpeed);
    }

    /**
     * Gust factor on the wind speed: slow swings of a few seconds, stronger in unstable air and heavy rain.
     *
     * @param time      seconds
     * @param place     a phase that differs between parts of a ship and between ships
     * @param roughness 0 (smooth air) to 1 (storm)
     */
    public static double gust(double time, double place, double roughness) {
        double s = 0.5 * Math.sin(time * 1.3 + place) + 0.3 * Math.sin(time * 2.9 + 1.7 * place) + 0.2 * Math.sin(time * 5.3 + 2.3 * place);
        return 1 + s * (0.08 + 0.32 * Math.max(0, Math.min(1, roughness)));
    }

    /** Roughness of the air from the grid's instability and precipitation. */
    public static double roughness(double instability, double precip) {
        return Math.max(0, Math.min(1, instability / 12 + precip / 2));
    }
}
