package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Checker tests for G1.5.5.10 (banks meet the water): no spills next to lakes and filled strips, on other seeds too,
 * and a column comes out the same whatever rectangle the sampler was prepared for (chunk filling vs single-column
 * callers such as getBaseHeight and /tc), since {@code sample} now reads neighbours.
 */
class BanksCheckTest {
    private static final RiverScan.Source S8675309 = RiverScan.Source.shared(8675309L);
    private static final RiverScan.Source USER = RiverScan.Source.shared(6686600550379519916L);

    @Test
    void noSpillAroundLakesAndStrips() throws Exception {
        // Lake and river shores, and the lake strips at (4800, 3035). Moved with the plate map (G1.9.10).
        RiverScan.Stats a = RiverScan.scan(S8675309, 3000, 5100, 3600, 5700, null);
        assertTrue(a.water() > 500, "no lake left here: move the test (" + a.water() + " wet columns)");
        assertEquals(0, a.above1(), "lakes: water above bank at (" + a.maxAboveX() + "," + a.maxAboveZ() + ")");
        RiverScan.Stats b = RiverScan.scan(S8675309, 4600, 2900, 5000, 3300, null);
        assertTrue(b.water() > 500, "no strip water left here: move the test (" + b.water() + " wet columns)");
        assertEquals(0, b.above1(), "strip: water above bank at (" + b.maxAboveX() + "," + b.maxAboveZ() + ")");
    }

    @org.junit.jupiter.api.Tag("slow")
    @Test
    void noSpillOnUserSeedLowlands() throws Exception {
        RiverScan.Stats a = RiverScan.scan(USER, -2300, 1000, -1700, 1600, null);
        assertTrue(a.water() > 500, "no water left here: move the test (" + a.water() + " wet columns)");
        assertEquals(0, a.above1(), "user seed: water above bank at (" + a.maxAboveX() + "," + a.maxAboveZ() + ")");
    }

    @org.junit.jupiter.api.Tag("slow")
    @Test
    void lowlandBanksMeetTheWaterOnUserSeed() {
        // Lowland squares with a plan river, found by scanning: the fixed window had to move twice when ranges and fault ridges made
        // it hills (G1.9.1, G1.9.20). Limit 15%: single lowland windows range 0-14%, and climate moves the layout by a few percent;
        // the spill bug this guards against was far above it. Hill windows run 15-47%.
        long[] e = new long[2];
        for (SpotFinder.Spot s : SpotFinder.lowRiverSquares(USER, -1, 0, 2, 1)) {
            long[] q = edgesWith(USER, s.x(), s.z(), s.x() + AreaPick.SIDE, s.z() + AreaPick.SIDE);
            System.out.println("lowland square " + s + ": " + q[1] + " of " + q[0] + " river edges high");
            e[0] += q[0];
            e[1] += q[1];
        }
        assertTrue(e[0] > 100, "too few river edges: " + e[0]);
        assertTrue(e[1] < e[0] * 0.15, e[1] + " of " + e[0] + " river edges stand 2+ above the water");
    }

    /** Same column, prepared as a chunk vs prepared for that single column (getBaseHeight, /tc). */
    @Test
    void sampleDoesNotDependOnPreparedRectangle() {
        ColumnSampler chunk = new ColumnSampler(S8675309), single = new ColumnSampler(S8675309);
        ColumnSampler.Column a = new ColumnSampler.Column(), b = new ColumnSampler.Column();
        Random rnd = new Random(7);
        int checked = 0, nearWater = 0;
        int[][] areas = {{3000, 5100, 3600, 5700}, {4600, 2900, 5000, 3300}, {1800, 6200, 2600, 7000}};
        for (int[] ar : areas) {
            for (int n = 0; n < 60; n++) {
                int cx = Math.floorDiv(ar[0] + rnd.nextInt(ar[2] - ar[0]), 16), cz = Math.floorDiv(ar[1] + rnd.nextInt(ar[3] - ar[1]), 16);
                chunk.prepareRivers(cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 15);
                // Edge columns of the chunk (neighbours lie in other chunks) plus a few inside.
                int[][] cols = {{0, 0}, {15, 0}, {0, 15}, {15, 15}, {0, 7}, {15, 8}, {7, 0}, {8, 15}, {5, 9}};
                for (int[] c : cols) {
                    int x = cx * 16 + c[0], z = cz * 16 + c[1];
                    chunk.sample(x, z, a);
                    single.prepareRivers(x, z, x, z);
                    single.sample(x, z, b);
                    if (a.waterTop != Integer.MIN_VALUE || b.waterTop != Integer.MIN_VALUE) nearWater++;
                    assertEquals(a.surfaceY, b.surfaceY, "surface at (" + x + "," + z + ")");
                    assertEquals(a.waterTop, b.waterTop, "water at (" + x + "," + z + ")");
                    assertEquals(a.lake, b.lake, "lake at (" + x + "," + z + ")");
                    checked++;
                }
            }
        }
        assertTrue(checked > 1000 && nearWater > 20, checked + " columns, " + nearWater + " wet");
    }

    static long[] edgesWith(RiverScan.Source src, int x0, int z0, int x1, int z1) {
        ColumnSampler cs = new ColumnSampler(src);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int w = x1 - x0, h = z1 - z0;
        int[] top = new int[w * h], wt = new int[w * h];
        byte[] k = new byte[w * h];
        for (int z = z0; z < z1; z++) {
            for (int x = x0; x < x1; x++) {
                if (((x - x0) & 15) == 0) cs.prepareRivers(x, z, x + 15, z);
                cs.sample(x, z, c);
                int i = (z - z0) * w + (x - x0);
                top[i] = c.surfaceY;
                wt[i] = c.waterTop;
                k[i] = (byte) (c.waterTop == Integer.MIN_VALUE || c.waterTop <= c.surfaceY ? 0 : c.river ? 1 : 2);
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
                    if (k[j] != 1) continue;
                    n++;
                    if (top[i] - wt[j] >= 2) high++;
                    break;
                }
            }
        }
        return new long[]{n, high};
    }
}
