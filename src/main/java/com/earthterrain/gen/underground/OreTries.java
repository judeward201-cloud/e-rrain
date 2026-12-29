package com.earthterrain.gen.underground;

import java.util.function.DoubleSupplier;

/**
 * How often one ore (or cave feature) is tried in a chunk and which tries are dropped at once (G1.6.1.9). One vanilla
 * layer stands for up to 8 layers here and rich rock holds up to {@code max} times the ore, so a feature is tried
 * {@code n} times and thinned; {@code n} is only as high as the feature's own height range and richest rock need.
 */
final class OreTries {
    /** Veins starting this far above the ground can't reach it (the largest vanilla vein is 64 blocks, ~6 high). */
    static final int ABOVE_GROUND = 16;

    final int n;
    /** The richest rock's factor: each world layer gets this many times the ore's amount, before the rock thins it. */
    final double max;
    private final OreHeights heights;
    private final int low;

    /** @param low lowest and @param high highest vanilla height the feature picks */
    OreTries(OreHeights heights, double max, int low, int high) {
        this.heights = heights;
        this.max = max;
        this.low = low;
        double s = heights.stretch(low);
        if (low < OreHeights.SEA && high >= 0) s = Math.max(s, 1);
        s = Math.max(s, heights.stretch(high));
        n = (int) Math.ceil(s * max - 1e-9);
    }

    /** False if every try would start too far above ground this high (a coal or iron range for mountains, in a plain). */
    boolean reaches(int ground) {
        return Math.floor(heights.toWorld(low)) <= ground + ABOVE_GROUND;
    }

    /** World height of a try at vanilla height {@code v}, or {@link OreHeights#DROP} if it is thinned out. */
    int height(int v, DoubleSupplier random) {
        if (random.getAsDouble() * n >= heights.stretch(v) * max) return OreHeights.DROP;
        return heights.pick(v, random.getAsDouble());
    }

    /**
     * Whether a try stays in rock of factor {@code rock}, given the lowest and highest factor the ore has anywhere. The
     * roll comes first: most tries are settled by those two, without the rock noise.
     */
    static boolean stays(double min, double max, DoubleSupplier rock, DoubleSupplier random) {
        if (min >= max) return true;
        double u = random.getAsDouble() * max;
        return u < min || u < rock.getAsDouble();
    }
}
