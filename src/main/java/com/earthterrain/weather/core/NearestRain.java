package com.earthterrain.weather.core;

/**
 * The rain (or snow, sleet, hail) nearest a point. {@code here}: it is falling on the point itself; otherwise
 * (dx, dz) leads to the centre of the nearest raining cell.
 */
public record NearestRain(boolean here, byte type, double precip, double dx, double dz) {
    /** Precipitation that counts as rain, the same as on the weather maps. */
    public static final double MIN = 0.02;

    public double distance() { return Math.hypot(dx, dz); }

    /** Compass bearing from the point to the rain, degrees (0 = north, 90 = east). */
    public double bearingDeg() {
        return (Math.toDegrees(Math.atan2(dx, -dz)) + 360) % 360;
    }

    /** Nearest rain to block (x, z) on the grid, or null if it is dry everywhere on it. */
    public static NearestRain find(AtmosphereGrid g, double x, double z) {
        int best = -1;
        double bestD = 0;
        for (int k = 0; k < g.n * g.n; k++) {
            if (g.precip[k] <= MIN) continue;
            double d = Math.hypot(centreX(g, k) - x, centreZ(g, k) - z);
            if (best < 0 || d < bestD) { best = k; bestD = d; }
        }
        if (best < 0) return null;
        // On the point itself rain is blended between cells, as instruments and the client read it.
        float at = g.cellAt(x, z) < 0 ? 0 : g.sampleAt(g.precip, x, z);
        if (at > MIN) return new NearestRain(true, g.ptype[best], at, 0, 0);
        return new NearestRain(false, g.ptype[best], g.precip[best], centreX(g, best) - x, centreZ(g, best) - z);
    }

    private static double centreX(AtmosphereGrid g, int k) { return g.originX + (k % g.n + 0.5) * g.cs; }

    private static double centreZ(AtmosphereGrid g, int k) { return g.originZ + (k / g.n + 0.5) * g.cs; }
}
