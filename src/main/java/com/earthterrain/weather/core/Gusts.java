package com.earthterrain.weather.core;

/**
 * Gusts that travel over the land with the simulated wind: one pattern for everything the wind moves, so that rain, snow and leaves answer the same gust
 * one after another. The average over a place is the simulated wind itself. Only for the eye.
 */
public final class Gusts {
    /** Blocks across the big gusts and the small ones in them. */
    private static final double BIG = 46, SMALL = 17;
    /** Blocks across the bands in which snow and sand run over the ground. */
    private static final double BAND = 9;

    private double x, z, oldX, oldZ;

    /** The wind (blocks/s) carries the pattern on for a tick. */
    public void tick(double windX, double windZ) {
        oldX = x;
        oldZ = z;
        x += windX / 20;
        z += windZ / 20;
    }

    /** Wind at a place as a share of the simulated one: about 0.5 to 1.5 in rough air ({@code rough} 1), 0.75 to 1.25 in smooth air. */
    public double at(double px, double pz, double partial, double rough) {
        double u = px - oldX - (x - oldX) * partial, v = pz - oldZ - (z - oldZ) * partial;
        double n = 0.65 * noise(u / BIG, v / BIG, 1) + 0.35 * noise(u / SMALL, v / SMALL, 2);
        return 1 + n * (0.3 + 0.35 * Math.max(0, Math.min(1, rough)));
    }

    /** 1 in the middle of a band, 0 between them. */
    public double band(double px, double pz) {
        double n = Math.abs(noise((px - x) / BAND, (pz - z) / BAND, 3)) / 0.22;
        return n >= 1 ? 0 : 1 - n * n;
    }

    /** Smooth noise from -1 to 1, 0 on average. */
    static double noise(double u, double v, int seed) {
        double fu = Math.floor(u), fv = Math.floor(v), a = u - fu, b = v - fv;
        long i = (long) fu, j = (long) fv;
        a = a * a * (3 - 2 * a);
        b = b * b * (3 - 2 * b);
        double low = hash(i, j, seed) * (1 - a) + hash(i + 1, j, seed) * a, high = hash(i, j + 1, seed) * (1 - a) + hash(i + 1, j + 1, seed) * a;
        return low * (1 - b) + high * b;
    }

    static double hash(long i, long j, int seed) {
        long h = i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL ^ seed * 0x165667B19E3779F9L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return ((h ^ h >>> 31) & 0xFFFFFF) / (double) 0x7FFFFF - 1;
    }
}
