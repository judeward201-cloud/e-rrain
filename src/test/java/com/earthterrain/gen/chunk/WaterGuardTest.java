package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.underground.CaveField;
import com.earthterrain.gen.underground.WaterGuard;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.6.1.1: nothing is dug close under or beside rivers, lakes or the sea, and chunks agree on the limit. */
@Tag("slow")
class WaterGuardTest {
    @Test
    void cavesKeepAwayFromWater() {
        long tColumns = 0, tCaves = 0, tGuard = 0;
        int wetColumns = 0, dug = 0, chunks = 0, close = 0;
        // (4608, 2112): the shore of a wide river between two looked-at blocks; (4992, 7296): streams 2-4 blocks wide (G1.9.13).
        // 128-block squares around water found by SpotFinder (G1.9.12.1): river shores, lake shores, steep rivers, joins.
        java.util.List<Object[]> l = new java.util.ArrayList<>();
        SpotFinder.Kind[] kinds = {SpotFinder.RIVER, SpotFinder.LAKE_SHORE, SpotFinder.STEEP_RIVER, SpotFinder.RIVER_JOIN};
        for (long seed : new long[] {8675309L, 42L, 6686600550379519916L}) {
            for (SpotFinder.Kind k : seed == 8675309L ? kinds : new SpotFinder.Kind[] {SpotFinder.RIVER}) {
                for (SpotFinder.Spot p : SpotFinder.atLeast(seed, k, seed == 8675309L ? 2 : 1, 1))
                    l.add(new Object[] {seed, Math.floorDiv(p.x() - 64, 16) * 16, Math.floorDiv(p.z() - 64, 16) * 16});
            }
        }
        Object[][] areas = l.toArray(new Object[0][]);
        for (Object[] a : areas) {
            long seed = (Long) a[0];
            int x0 = (Integer) a[1], z0 = (Integer) a[2], n = 128, m = 16, w = n + 2 * m;
            RiverScan.Source src = RiverScan.Source.shared(seed);
            CaveField field = new CaveField(seed);
            // The ground, with a rim.
            int[] top = new int[w * w];
            boolean[] wet = new boolean[w * w];
            int[] beside = new int[w * w];
            ColumnSampler cs = new ColumnSampler(src);
            ColumnSampler.Column c = new ColumnSampler.Column();
            long t0 = System.nanoTime();
            for (int bz = 0; bz < w; bz += 16) for (int bx = 0; bx < w; bx += 16) {
                cs.prepareRivers(x0 - m + bx, z0 - m + bz, x0 - m + bx + 15, z0 - m + bz + 15);
                for (int z = bz; z < bz + 16; z++) for (int x = bx; x < bx + 16; x++) {
                    cs.sample(x0 - m + x, z0 - m + z, c);
                    top[z * w + x] = c.surfaceY;
                    beside[z * w + x] = c.waterBeside;
                    if (wet[z * w + x] = c.waterTop > c.surfaceY) wetColumns++;
                }
            }
            tColumns += (System.nanoTime() - t0) * n * n / (w * w);
            for (int bz = 0; bz < n; bz += 16) for (int bx = 0; bx < n; bx += 16) {
                int[] own = new int[256], ownTop = new int[256];
                boolean[] ownWet = new boolean[256];
                int highest = Integer.MIN_VALUE;
                for (int i = 0; i < 256; i++) {
                    int q = (m + bz + (i >> 4)) * w + m + bx + (i & 15);
                    own[i] = top[q] - (wet[q] ? WaterGuard.BED : WaterGuard.GROUND);
                    ownTop[i] = top[q];
                    ownWet[i] = wet[q];
                    highest = Math.max(highest, own[i]);
                }
                t0 = System.nanoTime();
                CaveField.Mask mask = field.fill(x0 + bx, z0 + bz, 16, -508, highest);
                long t1 = System.nanoTime();
                int[] ceil = WaterGuard.ceilings(new ColumnSampler(src), x0 + bx, z0 + bz, ownTop, ownWet, true);
                tCaves += t1 - t0;
                tGuard += System.nanoTime() - t1;
                chunks++;
                // The same with only the water rule, and both again for a square half a chunk further on: where the two
                // overlap they must agree, or chunks would not meet along their border.
                int[] top2 = new int[256];
                boolean[] wet2 = new boolean[256];
                for (int i = 0; i < 256; i++) {
                    int q = (m + bz + 8 + (i >> 4)) * w + m + bx + 8 + (i & 15);
                    top2[i] = top[q];
                    wet2[i] = wet[q];
                }
                int[] water = WaterGuard.ceilings(new ColumnSampler(src), x0 + bx, z0 + bz, ownTop, ownWet, false);
                int[] ceil2 = WaterGuard.ceilings(new ColumnSampler(src), x0 + bx + 8, z0 + bz + 8, top2, wet2, true);
                int[] water2 = WaterGuard.ceilings(new ColumnSampler(src), x0 + bx + 8, z0 + bz + 8, top2, wet2, false);
                for (int dz = 8; dz < 16; dz++) for (int dx = 8; dx < 16; dx++) {
                    int i = dz * 16 + dx, i2 = (dz - 8) * 16 + dx - 8;
                    assertEquals(ceil[i], ceil2[i2], "two squares disagree at " + (x0 + bx + dx) + "," + (z0 + bz + dz));
                    assertEquals(water[i], water2[i2], "two squares disagree on water at " + (x0 + bx + dx) + "," + (z0 + bz + dz));
                }
                for (int i = 0; i < 256; i++) {
                    int dx = i & 15, dz = i >> 4, gx = m + bx + dx, gz = m + bz + dz;
                    // The lattice rule written out; more water may only lower it, and only near their water.
                    int want = own[i];
                    for (int oz = -8; oz <= 8; oz++) for (int ox = -8; ox <= 8; ox++) {
                        if ((gx + ox & 3) != 0 || (gz + oz & 3) != 0) continue;
                        int q = (gz + oz) * w + gx + ox;
                        want = Math.min(want, top[q] - (wet[q] ? 12 : 10));
                    }
                    String at = (x0 + bx + dx) + "," + (z0 + bz + dz);
                    assertTrue(ceil[i] <= want, "limit " + ceil[i] + " over " + want + " at " + at);
                    if (ceil[i] < want) {
                        // Not far below any ground or bed around: beds count up to 6 blocks deeper than the looked-at block (G1.6.1.10).
                        int lowest = Integer.MAX_VALUE;
                        for (int oz = -16; oz <= 15; oz++) for (int ox = -16; ox <= 15; ox++) {
                            int q = (gz + oz) * w + gx + ox;
                            lowest = Math.min(lowest, top[q] - (wet[q] ? 12 : 10));
                            // Dry ground a few blocks above nearby water answers for that water's bed (WaterGuard.look, G1.6.1.10).
                            if (beside[q] != Integer.MIN_VALUE) lowest = Math.min(lowest, beside[q] - 12);
                        }
                        assertTrue(ceil[i] >= lowest - 6, "limit " + ceil[i] + " from nowhere at " + at);
                    }
                    // The same for whatever may dig here, cave or not. Counted over all areas, below.
                    for (int oz = -7; oz <= 7; oz++) for (int ox = -7; ox <= 7; ox++) {
                        int q = (gz + oz) * w + gx + ox;
                        if (wet[q] && top[q] - 8 < water[i]) close++;
                    }
                    int high = Integer.MIN_VALUE;
                    for (int y = ceil[i]; y >= -508; y--) if (mask.get(dx, y, dz)) { high = y; break; }
                    if (high == Integer.MIN_VALUE) continue;
                    dug++;
                    // Every water column within 7 blocks, also those the guard didn't sample, keeps ground under and beside it.
                    for (int oz = -7; oz <= 7; oz++) for (int ox = -7; ox <= 7; ox++) {
                        int q = (gz + oz) * w + gx + ox;
                        if (wet[q]) assertTrue(high <= top[q] - 8, "cave at y " + high + " beside a bed at " + top[q] + " near " + (x0 + bx + dx) + "," + (z0 + bz + dz));
                    }
                }
            }
        }
        assertTrue(wetColumns > 500 && dug > 500, "areas too dull: " + wetColumns + " wet, " + dug + " dug columns");
        System.err.println("CAVES water closer than 8 blocks over the limit: " + close + " of " + chunks * 256 * 225);
        assertTrue(close < 20, "water too close to where caves may go: " + close); // 3,700 without the narrow rivers, 29 before G1.6.1.10
        System.err.printf("CAVES per chunk: columns %.0f us, cave field %.0f us, water guard %.0f us%n", tColumns / 1e3 / chunks, tCaves / 1e3 / chunks, tGuard / 1e3 / chunks);
    }
}
