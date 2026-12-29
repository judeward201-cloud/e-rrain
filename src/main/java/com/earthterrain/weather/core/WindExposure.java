package com.earthterrain.weather.core;

/**
 * How much of the wind reaches a point (G2.6.2): less behind walls, hills and trees on the upwind side, and under a roof.
 * Plain geometry over block and height lookups, no Minecraft.
 */
public final class WindExposure {
    private WindExposure() {}

    /** The world as the wind meets it. */
    public interface Ground {
        /** True when the block stops the wind. Unloaded ground counts as open. */
        boolean solid(int x, int y, int z);

        /** Y of the highest block that stops the wind in this column, or a very low number when it is not loaded. */
        int top(int x, int z);
    }

    /** How far upwind single blocks are looked at; further out only the ground's height counts. */
    static final int NEAR = 24;
    private static final int[] FAR = {40, 64, 96, 144};
    /** A hill shelters a point below a line rising by this much per block toward the hill (about 6 degrees at 0.1). */
    static final double SHELTER_SLOPE = 0.1;

    /**
     * Share of the wind's force at (x, y, z), 0 (enclosed) to 1 (open), for wind blowing toward (dirX, dirZ) (a unit vector).
     */
    public static double at(Ground g, double x, double y, double z, double dirX, double dirZ) {
        int by = (int) Math.floor(y);
        double open = 1;
        for (int d = 1; d <= NEAR; d++) {
            int bx = (int) Math.floor(x - dirX * d), bz = (int) Math.floor(z - dirZ * d);
            if (g.solid(bx, by, bz)) {
                // Right behind a wall there is almost no wind; it recovers over NEAR blocks. The wall's height counts too:
                // a point just below a low wall's top still gets gusts over it.
                double above = g.top(bx, bz) - by;
                double reach = Math.min(NEAR, 4 + 4 * Math.max(0, above));
                open = Math.min(1, (d - 1) / reach);
                break;
            }
        }
        if (open > 0) {
            for (int d : FAR) {
                double rise = g.top((int) Math.floor(x - dirX * d), (int) Math.floor(z - dirZ * d)) - y;
                double slope = rise / d;
                if (slope > 0) open = Math.min(open, Math.max(0.15, 1 - 0.85 * Math.min(1, slope / (3 * SHELTER_SLOPE))));
            }
        }
        boolean roof = g.top((int) Math.floor(x), (int) Math.floor(z)) > by;
        return open * (roof ? 0.5 : 1);
    }
}
