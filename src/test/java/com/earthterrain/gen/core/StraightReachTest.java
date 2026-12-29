package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.5.5.7: river reaches don't run long distances in one D8 direction. Reports the share of river length in runs of 8+ cells. */
@Tag("slow")
class StraightReachTest {
    static double straightShare(long seed, int rx, int rz) {
        RegionMaps m = RegionPipeline.generate(new WorldNoise(seed, GenSettings.DEFAULT), GenSettings.DEFAULT, rx, rz);
        int n = m.n;
        long total = 0, straight = 0;
        for (int c = 0; c < n * n; c++) {
            if (m.river[c] == 0 || m.receiver[c] < 0) continue;
            total++;
            // Run length of the same direction downstream from c (counted once per cell in a long run).
            int dir = m.receiver[c] - c, run = 1, x = m.receiver[c];
            while (m.receiver[x] >= 0 && m.river[x] != 0 && m.receiver[x] - x == dir && run < 64) { x = m.receiver[x]; run++; }
            int back = 0, p = c;
            // Count cells that sit in a run of 8 or more: look upstream along the same direction too.
            for (int up = c - dir; up >= 0 && up < n * n && m.receiver[up] == p && m.river[up] != 0 && back < 64; p = up, up -= dir) back++;
            if (run + back >= 8) straight++;
        }
        return total == 0 ? 0 : (double) straight / total;
    }

    @Test
    void fewLongStraightReaches() {
        StringBuilder msg = new StringBuilder();
        double worst = 0;
        for (long[] k : new long[][]{{8675309L, 0, 0}, {42L, 1, 0}}) {
            double s = straightShare(k[0], (int) k[1], (int) k[2]);
            msg.append(String.format("seed %d region %d,%d: %.1f%% of river cells in straight runs of 8+ cells%n", k[0], k[1], k[2], 100 * s));
            worst = Math.max(worst, s);
        }
        System.out.print(msg);
        assertTrue(worst < 0.2, msg.toString());
    }
}
