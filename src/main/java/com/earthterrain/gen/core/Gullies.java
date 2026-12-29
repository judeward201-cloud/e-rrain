package com.earthterrain.gen.core;

/**
 * Gullies and spurs that run downhill on mountainsides (G1.9.14), in about -1..1 (negative in a gully). Idea D1 of
 * "Terrain mods research", written fresh: each layer is a grid of cells, each cell a wave whose stripes run along the
 * downhill direction, centred on a jittered point; the 3x3 cells around a point are blended, so the stripes break and
 * join like branching gullies. The finer layer is weighted towards the gullies of the coarser one, so small gullies
 * feed big ones. A pure function of the noise, position and the ground's gradient; flat ground gets nothing.
 */
public final class Gullies {
    private Gullies() {}

    /** Cell size and stripe spacing (blocks) of the coarse and fine layer. */
    static final double CELL_A = 90, SPACING_A = 70, CELL_B = 40, SPACING_B = 30;
    /** Gradient (blocks per block) where gullies start and where they are full. */
    public static final double SLOPE_LO = 0.12, SLOPE_HI = 0.55;

    /**
     * How rounded the edge of a gully is. At 0 the side drops straight down from the edge: on steep volcanoes that drew a row of
     * bare steps of 3-6 blocks along every gully (G4.1.1.3). At 0.5 the side starts about as steep as the spur above it.
     */
    static final double RIM = 0.5, RIM_FULL = Math.sqrt(RIM * RIM + 1) - RIM;

    /** Strength 0..1 of gullies at a ground gradient of this size. */
    public static double strength(double gradLen) {
        return Grid.smoothstep(SLOPE_LO, SLOPE_HI, gradLen);
    }

    /**
     * Gully shape at (x, z) on ground whose height gradient is (gx, gz) blocks per block. Returns 0 on flat ground; the
     * caller scales it with its own detail amplitude and its fades (rivers, lakes).
     */
    public static double sample(Simplex n, double x, double z, double gx, double gz) {
        double len = Math.sqrt(gx * gx + gz * gz);
        double s = strength(len);
        if (s <= 0) return 0;
        // Across-slope unit vector: stripes vary along it, so they run downhill.
        double ax = -gz / len, az = gx / len;
        double a = layer(n, x, z, ax, az, CELL_A, SPACING_A, 0);
        double b = layer(n, x, z, ax, az, CELL_B, SPACING_B, 7000);
        // Fine gullies show more in coarse gullies than on coarse spurs: they branch off the big ones.
        double bw = 0.55 + 0.35 * (-a);
        return s * (0.65 * a + bw * 0.5 * b);
    }

    /** One layer: blended down-slope waves of the 3x3 cells around the point, about -1..1. */
    static double layer(Simplex n, double x, double z, double ax, double az, double cell, double spacing, double salt) {
        double cx = x / cell, cz = z / cell;
        int i0 = (int) Math.floor(cx), j0 = (int) Math.floor(cz);
        double sum = 0, wSum = 0;
        for (int dj = -1; dj <= 1; dj++) {
            for (int di = -1; di <= 1; di++) {
                int i = i0 + di, j = j0 + dj;
                double px = i + 0.5 + 0.4 * n.noise(i * 1.73 + salt, j * 1.37 - 311.0);
                double pz = j + 0.5 + 0.4 * n.noise(i * 1.29 - 517.0, j * 1.91 + salt);
                double dx = cx - px, dz = cz - pz;
                double d2 = dx * dx + dz * dz;
                double w = Math.max(0, 1 - d2 / 2.25);
                w *= w;
                if (w <= 0) continue;
                double phase = n.noise(i * 2.11 + 90.0, j * 2.47 + salt) * Math.PI;
                double across = (dx * ax + dz * az) * cell;
                // Sharpened cosine: narrow V gullies, rounder spurs.
                double c = Math.cos(2 * Math.PI * across / spacing + phase);
                double v = c >= 0 ? 0.5 * c * (2 - c) : -(Math.sqrt(RIM * RIM - c) - RIM) / RIM_FULL;
                sum += w * v;
                wSum += w;
            }
        }
        return wSum > 0 ? sum / wSum : 0;
    }
}
