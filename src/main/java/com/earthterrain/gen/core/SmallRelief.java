package com.earthterrain.gen.core;

/**
 * Relief of 1-8 blocks on top of the map height (G1.9.7.1): uneven ground (bumps and dips 10-30 blocks across) and, on
 * slopes, ledges (near-level treads with short steep risers). Both come in patches, so smooth meadows and even slopes
 * stay between the rough ones. A pure function of seed and position.
 */
public final class SmallRelief {
    private SmallRelief() {}

    /** Most blocks the bumps add or take away: in smooth patches, in rough patches, and more on steep ground. */
    static final double BUMP_SMOOTH = 0.35, BUMP_ROUGH = 2.0, BUMP_STEEP = 1.0;
    /** Ledges start at the first slope (blocks per block) and are full at the second. */
    static final double LEDGE_SLOPE_LO = 0.45, LEDGE_SLOPE_HI = 0.9;
    /** The same in deserts, where ledges stay as common and as level as before G1.9.21 (user, terrain batch 5). */
    public static final double DESERT_SLOPE_LO = 0.3, DESERT_SLOPE_HI = 0.7;
    /** Height of one ledge step, lowest and highest. */
    static final double STEP_MIN = 6, STEP_MAX = 12;
    /** Share of each step's height that is the riser; the rest is the tread. */
    static final double RISER = 0.3;
    /** Ground lower than the first height above the sea gets none (low coasts stay free of puddles); full at the second. */
    static final double SEA_LO = 1.5, SEA_HI = 8;

    /** How rough the ground is, 0 (smooth) to 1, in patches ~300 blocks across. Boulders like the same patches. */
    public static double roughness(WorldNoise wn, double x, double z) {
        return roughness(wn.smallRelief, x, z);
    }

    private static double roughness(Simplex n, double x, double z) {
        return Grid.smoothstep(-0.25, 0.55, n.noise(x / 310.0, z / 310.0) + 0.3 * n.noise(x / 90.0 + 50, z / 90.0 - 50));
    }

    /**
     * Height with small relief added.
     *
     * @param h     height above the sea
     * @param slope map slope, blocks per block
     * @param fade  1 far from water, 0 at rivers and lakes
     * @param riser gets how far the column is a ledge's riser, 0 to 1, where bare rock shows
     */
    public static double apply(WorldNoise wn, double x, double z, double h, double slope, double fade, double[] riser) {
        return apply(wn, x, z, h, slope, fade, 1, 0, riser);
    }

    /**
     * As above; ledges only take the share {@code shelves} that the rock holds (G1.9.24, {@code RockField.shelfWeight}),
     * and are the full rows of desert escarpments where {@code desert} is 1 ({@code RockField.desert}).
     */
    public static double apply(WorldNoise wn, double x, double z, double h, double slope, double fade, double shelves, double desert, double[] riser) {
        riser[0] = 0;
        fade *= Grid.smoothstep(SEA_LO, SEA_HI, h);
        if (fade <= 0) return h;
        Simplex n = wn.smallRelief;
        double rough = roughness(wn, x, z);
        double amp = BUMP_SMOOTH + (BUMP_ROUGH - BUMP_SMOOTH) * rough + BUMP_STEEP * rough * Grid.clamp(slope, 0, 1);
        double bump = 0.7 * n.noise(x / 29.0 + 700, z / 29.0 - 300) + 0.3 * n.noise(x / 13.0 - 200, z / 13.0 + 900);
        return ledges(n, x, z, h + fade * amp * bump, slope, fade * shelves, desert, riser);
    }

    /**
     * Turns part of a slope into steps: tread, riser, tread. Each layer has its own noise along the slope that says where
     * its riser shows, so a ledge runs some tens of blocks and dies out, instead of every layer ringing the hill.
     * Continuous: a step ends at the heights it started from.
     */
    private static double ledges(Simplex n, double x, double z, double h, double slope, double fade, double desert, double[] riser) {
        double k = fade * Grid.smoothstep(Grid.lerp(LEDGE_SLOPE_LO, DESERT_SLOPE_LO, desert), Grid.lerp(LEDGE_SLOPE_HI, DESERT_SLOPE_HI, desert), slope);
        if (k <= 0) return h;
        double step = STEP_MIN + (STEP_MAX - STEP_MIN) * (0.5 + 0.5 * n.noise(x / 900.0 + 33, z / 900.0 - 77));
        double q = (h + 6 * n.noise(x / 140.0 + 2100, z / 140.0 - 2100)) / step, layer = Math.floor(q), f = q - layer;
        // Only in rough patches, and few layers there (G1.9.21: rows of shelves on every hillside looked built).
        k *= Grid.lerp(roughness(n, x, z), 1, desert)
                * Grid.smoothstep(Grid.lerp(0.3, 0, desert), Grid.lerp(0.7, 0.5, desert), n.noise(x / 65.0 + 37.7 * layer, z / 65.0 - 1200));
        if (k <= 0) return h;
        if (Math.abs(f - 0.5) < 0.75 * RISER) riser[0] = k;
        // Treads keep part of the slope: sloping benches, not level shelves.
        double even = Grid.lerp(0.4, 0.1, desert);
        double stepped = even * f + (1 - even) * Grid.smoothstep(0.5 - RISER / 2, 0.5 + RISER / 2, f);
        return h + k * step * (stepped - f);
    }
}
