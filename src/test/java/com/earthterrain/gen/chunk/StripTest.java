package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * G1.5.5.13: thin strips of land flush with the water (or one block above it) between two bodies of water at the same
 * level are filled, between two rivers as well as next to a lake.
 */
class StripTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);

    /** Windows around places where rivers meet (seed 8675309, found by {@link SpotFinder}, G1.9.12.1). Left over: points of land where two rivers meet, flush with both. */
    @Test
    void stripsBetweenRiversFilled() {
        for (SpotFinder.Spot p : SpotFinder.atLeast(8675309L, SpotFinder.RIVER_JOIN, 4, 3)) {
            int[] n = strips(SRC, p.x() - 40, p.z() - 35, p.x() + 40, p.z() + 35);
            assertTrue(n[0] <= 14, n[0] + " strips left among " + n[1] + " wet columns near " + p);
        }
    }

    @Test
    void lakeStripsFilled() {
        int islets = 0;
        for (SpotFinder.Spot p : SpotFinder.atLeast(8675309L, SpotFinder.LAKE_SHORE, 4, 3)) {
            int[] n = strips(SRC, p.x() - 40, p.z() - 35, p.x() + 40, p.z() + 35);
            // G1.5.5.36: twice the water reaches the lake at (3392,7280), it lies 4 lower and a flat islet stands 1 above it (4 -> 15 columns).
            // G1.9.37: the lakes moved; a low islet about 12 wide and flush at its rim lies in the one at (6976,6848) (33 columns). One such islet may be.
            if (n[0] > 16) islets++;
            assertTrue(n[0] <= 36 && islets <= 1, n[0] + " strips left among " + n[1] + " wet columns near " + p);
        }
    }

    /** G1.5.5.22: flat shore at sea level, strips between sea ponds (seed 8675309, dam at 190,-540). */
    @Test
    void seaPondStripsFilled() {
        int[] n = strips(SRC, 160, -570, 240, -500); // 47 without the sea filling, 33 with it
        assertTrue(n[0] <= 38, n[0] + " strips left among " + n[1] + " wet columns");
    }

    /** {dry columns at most 1 above same-level water found within STRIP blocks on both sides along x or z, wet columns}. */
    static int[] strips(RiverScan.Source src, int x0, int z0, int x1, int z1) {
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int w = x1 - x0, h = z1 - z0;
        int[] top = new int[w * h], wt = new int[w * h];
        cs.prepareRivers(x0, z0, x1 - 1, z1 - 1);
        int wet = 0;
        for (int z = z0; z < z1; z++) {
            for (int x = x0; x < x1; x++) {
                cs.sample(x, z, c);
                int i = (z - z0) * w + (x - x0);
                top[i] = c.surfaceY;
                wt[i] = c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
                if (wt[i] != Integer.MIN_VALUE) wet++;
            }
        }
        int s = ColumnSampler.STRIP, n = 0;
        for (int z = s; z < h - s; z++) {
            for (int x = s; x < w - s; x++) {
                int i = z * w + x;
                if (wt[i] != Integer.MIN_VALUE) continue;
                boolean strip = false;
                for (int axis = 0; axis < 2 && !strip; axis++) {
                    int step = axis == 0 ? 1 : w;
                    int a = first(wt, i, step, s), b = first(wt, i, -step, s);
                    strip = a != Integer.MIN_VALUE && a == b && top[i] <= a + 1;
                }
                if (strip) n++;
            }
        }
        assertTrue(wet > 20, "no water left at " + x0 + "," + z0 + ": move the test (" + wet + " wet columns)");
        return new int[]{n, wet};
    }

    private static int first(int[] wt, int i, int step, int s) {
        for (int d = 1; d <= s; d++) if (wt[i + d * step] != Integer.MIN_VALUE) return wt[i + d * step];
        return Integer.MIN_VALUE;
    }
}
