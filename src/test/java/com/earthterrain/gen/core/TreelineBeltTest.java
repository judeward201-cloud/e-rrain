package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

/** G1.4.4.3: the belt between snow and hot or temperate biomes steps hot > forest > taiga > snow. */
class TreelineBeltTest {
    static final int N = 18;

    /** Left half snowy slopes, right half {@code other}; returns the belted row (all rows are equal). */
    private static BiomeId[] belt(BiomeId other) {
        byte[] b = new byte[N * N];
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) b[j * N + i] = (byte) (i < 6 ? BiomeId.SNOWY_SLOPES : other).ordinal();
        Biomes.treelineBelt(b, N);
        BiomeId[] row = new BiomeId[N];
        for (int i = 0; i < N; i++) row[i] = BiomeId.byId(b[5 * N + i]);
        // No two touching cells (8 neighbours) may clash anywhere.
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
            int ni = i + di, nj = j + dj;
            if (ni < 0 || nj < 0 || ni >= N || nj >= N) continue;
            BiomeId a = BiomeId.byId(b[j * N + i]), c = BiomeId.byId(b[nj * N + ni]);
            assertFalse(Biomes.incompatible(a, c), other + ": " + a + " touches " + c + " at " + i + "," + j);
        }
        return row;
    }

    @Test
    void hotStepsThroughForestAndTaiga() {
        for (BiomeId hot : new BiomeId[]{BiomeId.DESERT, BiomeId.SAVANNA, BiomeId.JUNGLE, BiomeId.SPARSE_JUNGLE}) {
            BiomeId[] r = belt(hot);
            assertEquals(BiomeId.SNOWY_SLOPES, r[5]);
            assertEquals(BiomeId.TAIGA, r[6], hot + " row");
            assertEquals(BiomeId.FOREST, r[7], hot + " row");
            assertEquals(BiomeId.FOREST, r[8], hot + " row");
            assertEquals(hot == BiomeId.JUNGLE ? BiomeId.SPARSE_JUNGLE : hot, r[9], hot + " row");
            assertEquals(hot, r[11], hot + " row");
        }
    }

    @Test
    void temperateGetsTaiga() {
        BiomeId[] r = belt(BiomeId.DARK_FOREST);
        assertEquals(BiomeId.TAIGA, r[6]);
        assertEquals(BiomeId.TAIGA, r[7]);
        assertEquals(BiomeId.DARK_FOREST, r[8]);
    }
}
