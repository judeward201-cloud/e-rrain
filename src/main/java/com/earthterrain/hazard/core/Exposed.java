package com.earthterrain.hazard.core;

import java.util.function.DoubleSupplier;

/**
 * Where lightning strikes in a square of ground: any column can be hit, but the chance grows with the cube of how far it stands out above the
 * middle height of the square. So summits, lone trees and towers are hit first, and flat ground evenly.
 */
public final class Exposed {
    private Exposed() {}

    /** Height of a column that is not known (its chunk is not loaded): never picked. */
    public static final int UNKNOWN = Integer.MIN_VALUE;

    /** Index of the column that is hit, or -1 if no height is known. {@code roll} gives 0 to 1, below 1. */
    public static int pick(int[] top, DoubleSupplier roll) {
        double mean = 0, all = 0;
        int known = 0;
        for (int h : top) if (h != UNKNOWN) { mean += h; known++; }
        if (known == 0) return -1;
        mean /= known;
        for (int h : top) if (h != UNKNOWN) all += weight(h - mean);
        double at = roll.getAsDouble() * all;
        int last = -1;
        for (int k = 0; k < top.length; k++) {
            if (top[k] == UNKNOWN) continue;
            last = k;
            at -= weight(top[k] - mean);
            if (at < 0) return k;
        }
        return last;
    }

    /** 1 on flat ground and in hollows, 27 two blocks above the middle height, about 9,000 for a tower of 20. */
    static double weight(double above) {
        double w = 1 + Math.max(0, above);
        return w * w * w;
    }
}
