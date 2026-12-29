package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.4.6: stray tiny biome patches merge into their surroundings. */
class TinyPatchTest {
    @Test
    void smallPatchMergesLargeStays() {
        int n = 20;
        byte[] b = new byte[n * n];
        java.util.Arrays.fill(b, (byte) BiomeId.FOREST.ordinal());
        b[5 * n + 5] = (byte) BiomeId.BIRCH_FOREST.ordinal(); // 1 cell
        for (int j = 10; j < 17; j++) for (int i = 10; i < 17; i++) b[j * n + i] = (byte) BiomeId.PLAINS.ordinal(); // 49 cells (zonal minimum, G1.4.7.6)
        int merged = Biomes.mergeTinyPatches(b, n);
        assertEquals(1, merged);
        assertEquals(BiomeId.FOREST.ordinal(), b[5 * n + 5]);
        assertEquals(BiomeId.PLAINS.ordinal(), b[11 * n + 11]);
    }

    @Test
    void zonalPatchUnder49CellsMerges() {
        int n = 20;
        byte[] b = new byte[n * n];
        java.util.Arrays.fill(b, (byte) BiomeId.SAVANNA.ordinal());
        for (int j = 6; j < 12; j++) for (int i = 6; i < 12; i++) b[j * n + i] = (byte) BiomeId.DESERT.ordinal(); // 36 cells
        assertEquals(1, Biomes.mergeTinyPatches(b, n));
        assertEquals(BiomeId.SAVANNA.ordinal(), b[8 * n + 8]);
    }

    @Test
    void shoresAndWaterAreLeftAlone() {
        int n = 20;
        byte[] b = new byte[n * n];
        java.util.Arrays.fill(b, (byte) BiomeId.FOREST.ordinal());
        b[5 * n + 5] = (byte) BiomeId.RIVER.ordinal();
        Biomes.mergeTinyPatches(b, n);
        assertEquals(BiomeId.RIVER.ordinal(), b[5 * n + 5]);
    }

    @Test
    void fewTinyPatchesLeftInARegion() {
        RegionMaps m = RegionPipeline.generate(new WorldNoise(8675309L, GenSettings.DEFAULT), GenSettings.DEFAULT, 0, 0);
        byte[] copy = m.biome.clone();
        int left = Biomes.mergeTinyPatches(copy, m.n);
        System.out.println("tiny patches left after assign: " + left);
        // The treeline belt runs again after merging and leaves a few thin belt patches on purpose (10 on this region,
        // 2026-12-09; before G1.4.6 there were 65+). D8-LTD rivers (G1.5.5.7) move the terrain: 18 here, 45 over six
        // regions against 35 before.
        // G1.4.7.8: desert and badlands count as tiny up to 244 cells, so more patches qualify: 29 here (2026-12-12).
        assertTrue(left <= 32, left + " tiny patches still mergeable after assign");
    }

    /** A 10 x 10 patch of {@code patch} in {@code land}, after the merge. */
    private static BiomeId patchIn(BiomeId patch, BiomeId land, int side) {
        int n = 30;
        byte[] b = new byte[n * n];
        java.util.Arrays.fill(b, (byte) land.ordinal());
        for (int j = 6; j < 6 + side; j++) for (int i = 6; i < 6 + side; i++) b[j * n + i] = (byte) patch.ordinal();
        Biomes.mergeTinyPatches(b, n);
        return BiomeId.byId(b[8 * n + 8]);
    }

    /** G1.4.11: on high ground a small patch that fits nothing around it goes, a big one or a fitting one stays. */
    @Test
    void highGroundIslandsMerge() {
        assertEquals(BiomeId.TAIGA, patchIn(BiomeId.COLD_STEPPE, BiomeId.TAIGA, 10));
        assertEquals(BiomeId.COLD_STEPPE, patchIn(BiomeId.TAIGA, BiomeId.COLD_STEPPE, 10));
        assertEquals(BiomeId.COLD_STEPPE, patchIn(BiomeId.COLD_STEPPE, BiomeId.TAIGA, 16)); // 256 cells
        assertEquals(BiomeId.TAIGA, patchIn(BiomeId.TAIGA, BiomeId.ALPINE_TUNDRA, 10)); // one class off
        assertEquals(BiomeId.COLD_STEPPE, patchIn(BiomeId.COLD_STEPPE, BiomeId.WINDSWEPT_HILLS, 10)); // fits any class
    }
}
