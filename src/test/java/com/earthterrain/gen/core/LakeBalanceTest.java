package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Lake water balance (spec, Testing): a basin holds a lake only when its inflow covers the evaporation from its surface. */
class LakeBalanceTest {
    private static final int N = 64;
    private static final float TEMP = 0.5f;

    /** A slope down to the west with one round basin in the middle. */
    private static RegionMaps basin(double rain) {
        RegionMaps m = new RegionMaps(0, 0, N, 0, 32);
        for (int c = 0; c < N * N; c++) {
            int i = c % N, j = c / N;
            double r = Math.hypot(i - 32, j - 32);
            m.height[c] = (float) (200 + 2 * i - (r < 8 ? 40 * (1 - r / 8) : 0));
            m.temp[c] = TEMP;
            m.rain[c] = (float) rain;
        }
        return m;
    }

    private static int lakeCells(RegionMaps m) {
        int k = 0;
        for (int c = 0; c < N * N; c++) if (m.isLake(c)) k++;
        return k;
    }

    private static RegionMaps finish(RegionMaps m) {
        Hydrology.finish(m, GenSettings.DEFAULT, Drainage.compute(m.height, N));
        return m;
    }

    @Test
    void lakeNeedsEnoughInflow() {
        RegionMaps one = basin(1);
        Drainage d = Drainage.compute(one.height, N);
        float[] flow = d.flow(one.height, one.rain, 32);
        double inflow = 0;
        int wet = 0;
        for (int c = 0; c < N * N; c++) {
            if (d.filled[c] - one.height[c] <= 1.5) continue;
            wet++;
            inflow = Math.max(inflow, flow[c]);
        }
        assertTrue(wet > 30, "the test basin is a real basin: " + wet);
        double breakEven = wet * GenSettings.DEFAULT.lakeEvaporation() * Grid.clamp(TEMP + 0.3, 0.15, 1) / inflow;

        assertEquals(0, lakeCells(finish(basin(0.98 * breakEven))), "too dry for a lake");
        RegionMaps lake = finish(basin(1.02 * breakEven));
        assertEquals(wet, lakeCells(lake), "just wet enough: the whole basin fills");
        float level = Float.NaN;
        for (int c = 0; c < N * N; c++) {
            if (!lake.isLake(c)) continue;
            if (Float.isNaN(level)) level = lake.lakeSurface[c];
            assertEquals(level, lake.lakeSurface[c], "one level");
            assertTrue(lake.height[c] < level, "water stands over the ground");
            assertTrue(level <= d.filled[c] + 1, "the lake can't stand above its spill point");
        }
    }

    @Test
    void realLakesAreFed() {
        GenSettings s = GenSettings.DEFAULT;
        int lakes = 0;
        for (long seed : new long[] {42L, 8675309L}) {
            RegionMaps m = RegionPipeline.generate(new WorldNoise(seed, s), s, 0, 0);
            Drainage d = Drainage.compute(m.height, m.n);
            double area = (m.cellSize / 32.0) * (m.cellSize / 32.0);
            boolean[] seen = new boolean[m.n * m.n];
            int[] queue = new int[m.n * m.n];
            for (int start = 0; start < seen.length; start++) {
                if (seen[start] || !deep(m, d, start)) continue;
                int head = 0, tail = 0;
                queue[tail++] = start;
                seen[start] = true;
                double inflow = 0, temp = 0;
                boolean lake = false;
                while (head < tail) {
                    int c = queue[head++], i = c % m.n, j = c / m.n;
                    inflow = Math.max(inflow, m.flow[c]);
                    temp += m.temp[c];
                    lake |= m.isLake(c);
                    for (int q = 0; q < 4; q++) {
                        int ni = i + Grid.DX8[q], nj = j + Grid.DZ8[q], nc = nj * m.n + ni;
                        if (ni < 0 || nj < 0 || ni >= m.n || nj >= m.n || seen[nc] || !deep(m, d, nc)) continue;
                        seen[nc] = true;
                        queue[tail++] = nc;
                    }
                }
                if (!lake) continue;
                lakes++;
                double evaporation = tail * area * s.lakeEvaporation() * Grid.clamp(temp / tail + 0.3, 0.15, 1);
                assertTrue(inflow >= evaporation, "seed " + seed + ": lake of " + tail + " cells at " + m.globalI(start) * m.cellSize + ","
                        + m.globalJ(start) * m.cellSize + " gets " + inflow + " but loses " + evaporation);
            }
        }
        assertTrue(lakes > 5, "the regions have lakes to check: " + lakes);
    }

    private static boolean deep(RegionMaps m, Drainage d, int c) {
        return m.height[c] > 0 && d.filled[c] - m.height[c] > 1.5;
    }
}
