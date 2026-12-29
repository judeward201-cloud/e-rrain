package com.earthterrain.gen.underground;

/**
 * Vanilla's big ore veins: winding tubes of copper ore in granite and of iron ore in tuff, with a few raw metal blocks.
 * Vanilla makes them in its noise generator, which this world doesn't use, so the same rules run here. Copper keeps its
 * heights (Y 0 to 50); iron, in the deepslate, follows {@link OreHeights} down to the floor. Depends only on the seed
 * and position; safe to use from several threads. Plain maths; {@link OreVeinPlacer} connects it to the game.
 */
public final class OreVeins {
    /** Noise is read on this lattice and interpolated, as vanilla does. */
    static final int CELL = 4, CELL_Y = 8;
    /** How strong the veininess must be for a vein, and where it is richest. */
    private static final double THRESHOLD = 0.4, RICH = 0.6;
    /** Half thickness of the tubes, in noise units. */
    private static final double TUBE = 0.08;

    /** What a vein block is. */
    enum Kind { COPPER_ORE, RAW_COPPER, GRANITE, IRON_ORE, RAW_IRON, TUFF }

    enum Vein {
        COPPER(0, 50, Kind.COPPER_ORE, Kind.RAW_COPPER, Kind.GRANITE),
        IRON(-60, -8, Kind.IRON_ORE, Kind.RAW_IRON, Kind.TUFF);

        final int minVanilla, maxVanilla;
        final Kind ore, raw, filler;

        Vein(int min, int max, Kind ore, Kind raw, Kind filler) {
            minVanilla = min; maxVanilla = max;
            this.ore = ore; this.raw = raw; this.filler = filler;
        }
    }

    /** Smooth 3D noise around 0, at most about 1 either way. */
    @FunctionalInterface
    interface Noise {
        double getValue(double x, double y, double z);
    }

    /** Receives the blocks of a vein. */
    @FunctionalInterface
    interface Sink {
        void set(int x, int y, int z, Kind kind);
    }

    private final Noise veininess, a, b, gap;
    private final long seed;
    private final int minY, maxY;
    private final int[] low = new int[Vein.values().length], high = new int[Vein.values().length];

    OreVeins(Noise veininess, Noise a, Noise b, Noise gap, long seed, OreHeights heights) {
        this.veininess = veininess; this.a = a; this.b = b; this.gap = gap; this.seed = seed;
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (Vein v : Vein.values()) {
            lo = Math.min(lo, low[v.ordinal()] = (int) Math.round(heights.toWorld(v.minVanilla)));
            hi = Math.max(hi, high[v.ordinal()] = (int) Math.round(heights.toWorld(v.maxVanilla)));
        }
        minY = lo; maxY = hi;
    }

    /** All vein blocks of the chunk whose corner is (x0, z0). */
    void chunk(int x0, int z0, Sink out) {
        int n = 16 / CELL + 1, cy0 = Math.floorDiv(minY, CELL_Y), layers = Math.floorDiv(maxY, CELL_Y) - cy0 + 2;
        double[] v = new double[n * n * layers];
        for (int j = 0, k = 0; j < layers; j++) for (int i = 0; i < n * n; i++, k++) {
            v[k] = veininess.getValue((x0 + i % n * CELL) * 1.5, (cy0 + j) * CELL_Y * 1.5, (z0 + i / n * CELL) * 1.5);
        }
        double[] cv = new double[8], ca = new double[8], cb = new double[8]; // corners; bits: 1 = x, 2 = z, 4 = y
        for (int j = 0; j < layers - 1; j++) for (int cz = 0; cz < n - 1; cz++) for (int cx = 0; cx < n - 1; cx++) {
            double most = 0;
            for (int c = 0; c < 8; c++) {
                cv[c] = v[((j + (c >> 2)) * n + cz + (c >> 1 & 1)) * n + cx + (c & 1)];
                most = Math.max(most, Math.abs(cv[c]));
            }
            if (most < THRESHOLD) continue; // most of the world
            int bx = x0 + cx * CELL, by = (cy0 + j) * CELL_Y, bz = z0 + cz * CELL;
            for (int c = 0; c < 8; c++) {
                double x = (bx + (c & 1) * CELL) * 4.0, y = (by + (c >> 2) * CELL_Y) * 4.0, z = (bz + (c >> 1 & 1) * CELL) * 4.0;
                ca[c] = a.getValue(x, y, z);
                cb[c] = b.getValue(x, y, z);
            }
            for (int dy = 0; dy < CELL_Y; dy++) for (int dz = 0; dz < CELL; dz++) for (int dx = 0; dx < CELL; dx++) {
                double fx = dx / (double) CELL, fy = dy / (double) CELL_Y, fz = dz / (double) CELL;
                if (Math.abs(lerp(ca, fx, fy, fz)) >= TUBE || Math.abs(lerp(cb, fx, fy, fz)) >= TUBE) continue;
                Kind kind = at(bx + dx, by + dy, bz + dz, lerp(cv, fx, fy, fz));
                if (kind != null) out.set(bx + dx, by + dy, bz + dz, kind);
            }
        }
    }

    /** The block at a place inside a tube, or null where the rock stays. The rules of vanilla's OreVeinifier. */
    private Kind at(int x, int y, int z, double toggle) {
        Vein vein = toggle > 0 ? Vein.COPPER : Vein.IRON;
        int edge = Math.min(high[vein.ordinal()] - y, y - low[vein.ordinal()]);
        double strength = Math.abs(toggle);
        // Veins thin out towards the ends of their height range.
        if (edge < 0 || strength - 0.2 * (1 - Math.min(1, edge / 20.0)) < THRESHOLD) return null;
        if (random(x, y, z, 1) > 0.7) return null;
        double ore = 0.1 + 0.2 * Math.max(0, Math.min(1, (strength - THRESHOLD) / (RICH - THRESHOLD)));
        if (random(x, y, z, 2) < ore && gap.getValue(x, y, z) > -0.3) return random(x, y, z, 3) < 0.02 ? vein.raw : vein.ore;
        return vein.filler;
    }

    /** Evenly spread number in 0..1 for a block; {@code n} gives independent ones. */
    private double random(int x, int y, int z, int n) {
        long h = seed + n * 0x9E3779B97F4A7C15L + x * 0xD1342543DE82EF95L + y * 0xA0761D6478BD642FL + z * 0xE7037ED1A0B428DBL;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-53;
    }

    private static double lerp(double[] c, double fx, double fy, double fz) {
        double y0 = mix(mix(c[0], c[1], fx), mix(c[2], c[3], fx), fz), y1 = mix(mix(c[4], c[5], fx), mix(c[6], c[7], fx), fz);
        return mix(y0, y1, fy);
    }

    private static double mix(double p, double q, double f) {
        return p + (q - p) * f;
    }
}
