package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Banks meet the water (seed 8675309, sampled as chunk filling does). River banks used to start two blocks above the
 * water surface everywhere (95.6% of lowland river edges stood 2+ blocks over the water), and lake shores kept their
 * fine-detail noise, so both stood as dirt walls over the water.
 */
class BanksTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);

    /** {edge columns, edge columns whose ground top stands 2+ blocks above the water beside them} for rivers or lakes. */
    static long[] edges(int x0, int z0, int x1, int z1, boolean lakes) {
        ColumnSampler cs = new ColumnSampler(SRC);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int w = x1 - x0, h = z1 - z0;
        int[] top = new int[w * h], wt = new int[w * h];
        byte[] k = new byte[w * h];
        for (int bz = z0; bz < z1; bz += 64) {
            for (int bx = x0; bx < x1; bx += 64) {
                cs.prepareRivers(bx, bz, Math.min(x1, bx + 64) - 1, Math.min(z1, bz + 64) - 1);
                for (int z = bz; z < Math.min(z1, bz + 64); z++) {
                    for (int x = bx; x < Math.min(x1, bx + 64); x++) {
                        cs.sample(x, z, c);
                        int i = (z - z0) * w + (x - x0);
                        top[i] = c.surfaceY;
                        wt[i] = c.waterTop;
                        boolean wet = c.waterTop != Integer.MIN_VALUE && c.waterTop > c.surfaceY;
                        k[i] = (byte) (!wet ? 0 : c.lake ? 2 : c.river ? 1 : 3);
                    }
                }
            }
        }
        long n = 0, high = 0;
        int[] dx = {1, -1, 0, 0}, dz = {0, 0, 1, -1};
        for (int z = 1; z < h - 1; z++) {
            for (int x = 1; x < w - 1; x++) {
                int i = z * w + x;
                if (k[i] != 0) continue;
                for (int q = 0; q < 4; q++) {
                    int j = (z + dz[q]) * w + x + dx[q];
                    if (k[j] != (lakes ? 2 : 1)) continue;
                    n++;
                    if (top[i] - wt[j] >= 2) high++;
                    break;
                }
            }
        }
        return new long[]{n, high};
    }

    /** Summed over several windows of a region (G1.5.5.17): one window says more about where a river runs than about its banks. */
    private static long[] sum(IncisionScan.Where where, boolean lakes, int windows) {
        long[] sum = new long[2];
        for (IncisionScan.Window w : IncisionScan.some(SRC, 0, 0, where, windows)) {
            long[] e = edges(w.x0(), w.z0(), w.x1(), w.z1(), lakes);
            sum[0] += e[0];
            sum[1] += e[1];
        }
        return sum;
    }

    @Test
    void lowlandRiverBanksMeetTheWater() {
        long[] e = sum(IncisionScan.Where.LOW, false, 4);
        assertTrue(e[0] > 1000, "too few river edges to judge: " + e[0]);
        assertTrue(e[1] < e[0] * 0.1, e[1] + " of " + e[0] + " river edges stand 2+ blocks above the water");
    }

    @Test
    void lakeShoresMeetTheWater() {
        long[] e = sum(IncisionScan.Where.LAKE, true, 8);
        assertTrue(e[0] > 1000, "too few lake edges to judge: " + e[0]);
        assertTrue(e[1] < e[0] * 0.05, e[1] + " of " + e[0] + " lake edges stand 2+ blocks above the water");
    }

    @Test
    void waterNeverSpillsOverABank() throws Exception {
        // Flush banks must not leave dry ground below the water beside it (river levels blend at junctions).
        RiverScan.Stats s = RiverScan.scan(SRC, 3500, 5000, 4140, 5640, null);
        assertTrue(s.water() > 1000, "too little water to judge: " + s.water());
        assertEquals(0, s.above1(), "water above bank at (" + s.maxAboveX() + "," + s.maxAboveZ() + ")");
    }
}
