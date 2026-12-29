package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.BiomeId;
import org.junit.jupiter.api.Test;

/**
 * G1.4.4.2: biome patches don't line up with the map-cell grid. Without a warp, biome changes cluster at cell
 * boundaries (peak/mean about 1.5 on seeds 8675309 and 42); with it they spread over the whole cell (about 1.04).
 */
@org.junit.jupiter.api.Tag("slow")
class BiomeGridWarpTest {
    /** Peak-to-mean ratio of biome-change counts by (x mod cell) and (z mod cell), in 8 bins. */
    static double gridPeak(long seed, int x0, int z0, int n) {
        ColumnSampler s = new ColumnSampler(RiverScan.Source.shared(seed));
        int cell = s.cellSizeForTests();
        BiomeId[] b = new BiomeId[n * n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) b[j * n + i] = s.biomeAt(x0 + i, z0 + j);
        double[] bins = new double[8];
        for (int j = 0; j < n; j++) for (int i = 0; i + 1 < n; i++) {
            if (b[j * n + i] != b[j * n + i + 1]) bins[(int) (Math.floorMod(x0 + i + 1, cell) * 8L / cell)]++;
        }
        for (int j = 0; j + 1 < n; j++) for (int i = 0; i < n; i++) {
            if (b[j * n + i] != b[(j + 1) * n + i]) bins[(int) (Math.floorMod(z0 + j + 1, cell) * 8L / cell)]++;
        }
        double max = 0, sum = 0;
        for (double v : bins) { max = Math.max(max, v); sum += v; }
        return max / (sum / 8);
    }

    @Test
    void biomeEdgesDontFollowTheCellGrid() {
        for (long seed : new long[]{8675309L, 42L}) {
            double p = gridPeak(seed, 2000, 2000, 1500);
            System.out.println("seed " + seed + " grid peak/mean " + p);
            assertTrue(p < 1.25, "seed " + seed + ": biome edges cluster on the cell grid, peak/mean " + p);
        }
    }
}
