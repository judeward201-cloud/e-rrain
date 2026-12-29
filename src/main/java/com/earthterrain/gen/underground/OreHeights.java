package com.earthterrain.gen.underground;

/**
 * Maps heights made for the vanilla Overworld (-64 to 320) onto this much taller world, for ores. Three zones, each
 * linear: vanilla's deepslate (-64..0) covers everything down to the world floor, 0..63 stays as it is, and 63..320
 * reaches the build limit. So the sea, the deepslate line, the floor and the top line up in both worlds.
 */
public final class OreHeights {
    public static final int VANILLA_MIN = -64, VANILLA_TOP = 320, SEA = 63;

    private final double deep, high;

    /** @param minY lowest block; @param topY one above the highest block */
    public OreHeights(int minY, int topY) {
        deep = minY / (double) VANILLA_MIN;
        high = (topY - SEA) / (double) (VANILLA_TOP - SEA);
    }

    /** World height of a vanilla height; heights outside vanilla's range land outside the world. */
    public double toWorld(double vanillaY) {
        return vanillaY < 0 ? vanillaY * deep : vanillaY <= SEA ? vanillaY : SEA + (vanillaY - SEA) * high;
    }

    /** How many world layers stand for the one vanilla layer {@code vanillaY}. */
    public double stretch(int vanillaY) {
        return vanillaY < 0 ? deep : vanillaY < SEA ? 1 : high;
    }

    public double maxStretch() {
        return Math.max(1, Math.max(deep, high));
    }

    /** A block inside the world layers that stand for {@code vanillaY}; {@code u} is uniform in 0..1. */
    public int pick(int vanillaY, double u) {
        return (int) Math.floor(toWorld(vanillaY) + u * stretch(vanillaY));
    }

    /**
     * For a feature or carver tried {@code tries} times: vanilla height {@code v} moved into this world, or
     * {@code none} for a try thinned out, so starts per world layer match vanilla's per vanilla layer.
     */
    public int fittedStart(int tries, int none, int v, java.util.function.DoubleSupplier random) {
        if (random.getAsDouble() * tries >= stretch(v)) return none;
        return pick(v, random.getAsDouble());
    }
    /** {@link #fitGuessed}'s answer for a try that is thinned out. */
    public static final int DROP = Integer.MIN_VALUE;

    /**
     * For an ore whose height comes from a mod's own placement modifier, which we can only guess picks heights: the
     * modifier turned a try at {@code inY} into {@code outY} in a vanilla-sized world. A changed height inside vanilla's
     * range is moved like any ore's; an unchanged one (the modifier was a filter) or one outside vanilla's range (the
     * mod already read this world's height) stays as it is. Either way the try is thinned so the ore's amount stays its
     * own: {@code tries} tries stand for one, and up to {@code max} times the amount is kept for the rock's richness.
     *
     * @return the height in this world, or {@link #DROP}
     */
    public int fitGuessed(int tries, double max, int inY, int outY, java.util.function.DoubleSupplier random) {
        boolean moved = outY != inY && outY >= VANILLA_MIN && outY < VANILLA_TOP;
        double keep = (moved ? stretch(outY) : 1) * max / tries;
        if (random.getAsDouble() >= keep) return DROP;
        return moved ? pick(outY, random.getAsDouble()) : outY;
    }
}
