package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * G1.9.11: the ground has no creases along the map-cell grid. Bilinear interpolation put every change of slope on the
 * lines through cell centres, which showed as dead straight ridge lines on smooth mountainsides (seed 8675309, z 3760).
 */
class GridCreaseTest {
    /** Highest share of slope change at one offset within the cell, against the mean over all offsets (1 = evenly spread). */
    static double creasePeak(ColumnSampler s, int x0, int z0, int n, int step) {
        int cell = s.cellSizeForTests();
        double[] bins = new double[cell];
        for (int line = 0; line < n; line += step) {
            for (int axis = 0; axis < 2; axis++) {
                double a = at(s, axis, x0, z0, line, -1), b = at(s, axis, x0, z0, line, 0);
                for (int i = 0; i < n; i++) {
                    double c = at(s, axis, x0, z0, line, i + 1);
                    if (a > 2 && b > 2 && c > 2) bins[Math.floorMod((axis == 0 ? x0 : z0) + i, cell)] += Math.abs(a - 2 * b + c);
                    a = b;
                    b = c;
                }
            }
        }
        double max = 0, sum = 0;
        for (double v : bins) { max = Math.max(max, v); sum += v; }
        return max / (sum / cell);
    }

    private static double at(ColumnSampler s, int axis, int x0, int z0, int line, int i) {
        return axis == 0 ? s.ground(x0 + i, z0 + line) : s.ground(x0 + line, z0 + i);
    }

    @Test
    void slopeChangesDontSitOnTheCellGrid() {
        ColumnSampler s = new ColumnSampler(RiverScan.Source.shared(8675309L));
        double p = creasePeak(s, 1600, 1600, 4096, 61);
        System.out.println("crease peak/mean " + p);
        assertTrue(p < 2.5, "slope changes sit on the cell grid, peak/mean " + p);
    }
}
