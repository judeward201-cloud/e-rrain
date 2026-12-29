package com.earthterrain.gen.chunk;

import com.earthterrain.gen.core.Grid;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.Simplex;

/**
 * High cliffs on some hard, open coasts (G1.7.2.1.10, user 2026-12-23): where the rock is toughest and the open sea strikes it, the waves cut its foot back
 * while the land behind still stands at its old height, so the ground ends in a sheer face instead of running down to the shore.
 *
 * <p>The map's 32-block cells wear hard shores down to a low slope. Here the land beside the sea gets the height back it had: most at the brink, less and less inland
 * and toward sheltered water, and nothing near rivers, lakes and deltas, which keep their valleys. Along the shore the height follows slow noise and the rock's
 * hardness, so a cliff rises and sinks over some hundred blocks. Only {@link ColumnSampler} uses it: the region maps, their rivers and peaks don't change.
 */
final class SeaCliffs {
    private SeaCliffs() {}

    /** Tools and tests switch it off to compare. */
    static volatile boolean ENABLED = true;

    /** Lowest and highest lift of a cliff (blocks). */
    static final double LEAST = 16, MOST = 46;
    /** Toughness from which cliffs begin, and of the highest. */
    static final double TOUGH_LO = 0.1, TOUGH_FULL = 0.28, TOUGH_MOST = 0.6;
    /** Share of sea around ({@link com.earthterrain.gen.core.Coast#exposure}) under which nothing is lifted: about 130 blocks inland, or in a closed bay; and from which all is. */
    static final double SEA_LO = 0.08, SEA_HI = 0.34;
    /** Distance from a river's edge at which the lift begins and is whole; the same from a lake. */
    static final double RIVER_LO = 50, RIVER_HI = 200, LAKE_LO = 20, LAKE_HI = 90;

    /** Where the rock of a coast is toughest, about -1 to 1, changing over some hundred blocks. */
    static double tough(Simplex noise, double x, double z) {
        return noise.noise(x / 900.0 + 810, z / 900.0 - 330);
    }

    /** Lift at the brink of a cliff, before sea, rivers and lakes are looked at. */
    static double height(double tough, double hardness) {
        if (tough <= TOUGH_LO) return 0;
        return Grid.lerp(LEAST, MOST, Grid.smoothstep(TOUGH_LO, TOUGH_MOST, tough)) * Grid.smoothstep(TOUGH_LO, TOUGH_FULL, tough)
                * Grid.smoothstep(RockField.HARDNESS[RockField.CHALK] + 0.1, RockField.HARDNESS[RockField.LIMESTONE], hardness);
    }

    /** Share of the lift by the smooth ground {@code g} over the sea: a sheer face within some blocks of the shore, all of it on top, less where the land is high by itself. */
    static double face(double g, double slope) { return Grid.smoothstep(0.3, 0.3 + Math.max(1.2, 6 * slope), g); }

    static double top(double g, double lift) { return 1 - Grid.smoothstep(0.1 * lift, 1.7 * lift + 4, g); }
}
