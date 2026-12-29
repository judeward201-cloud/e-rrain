package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * G5.5.3, spec "Biome assignment": touching climate-grid cells never jump more than 2 grid steps (temperature or rain
 * bin) unless their heights differ by 250 blocks or more.
 */
class BiomeNeighbourRuleTest {
    @Test
    void realRegionsKeepTheRule() {
        StringBuilder all = new StringBuilder();
        int total = 0;
        long[][] cases = {{12345L, 0, 0}, {8675309L, 1, 0}, {42L, 0, -1}};
        for (long[] k : cases) {
            RegionMaps m = RegionPipeline.generate(new WorldNoise(k[0], GenSettings.DEFAULT), GenSettings.DEFAULT, (int) k[1], (int) k[2]);
            Biomes.Cells c = Biomes.classify(m);
            int before = Biomes.ruleViolations(c.grid(), c.tBin(), c.rBin(), m.height, m.n);
            Biomes.neighbourRule(c.grid(), c.tBin(), c.rBin(), m.height, m.n);
            int after = Biomes.ruleViolations(c.grid(), c.tBin(), c.rBin(), m.height, m.n);
            all.append("seed ").append(k[0]).append(" region ").append(k[1]).append(',').append(k[2])
                    .append(": ").append(before).append(" jumps before the rule, ").append(after).append(" after\n");
            total += after;
        }
        System.out.print(all);
        assertEquals(0, total, all.toString());
    }

    @Test
    void ruleSmoothsASyntheticJump() {
        // Snowy-dry next to hot-wet on flat ground: must be smoothed; the same jump across a 300-block cliff stays.
        int n = 4;
        boolean[] grid = new boolean[n * n];
        java.util.Arrays.fill(grid, true);
        int[] t = new int[n * n], r = new int[n * n];
        float[] flat = new float[n * n], cliff = new float[n * n];
        for (int c = 0; c < n * n; c++) {
            boolean right = c % n >= 2;
            t[c] = right ? 4 : 0;
            r[c] = right ? 4 : 0;
            flat[c] = 60;
            cliff[c] = right ? 400 : 60;
        }
        int[] t2 = t.clone(), r2 = r.clone();
        assertTrue(Biomes.ruleViolations(grid, t, r, flat, n) > 0);
        Biomes.neighbourRule(grid, t, r, flat, n);
        assertEquals(0, Biomes.ruleViolations(grid, t, r, flat, n));
        assertEquals(0, Biomes.ruleViolations(grid, t2, r2, cliff, n));
        Biomes.neighbourRule(grid, t2, r2, cliff, n);
        assertEquals(4, t2[2], "a jump across a 250+ block height difference is allowed");
    }
}
