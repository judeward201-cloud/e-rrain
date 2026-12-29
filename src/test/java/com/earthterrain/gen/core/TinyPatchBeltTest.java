package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** G1.4.4.6: merging a tiny patch never puts a forest next to snow, diagonals included. */
class TinyPatchBeltTest {
    @Test
    void tinyTaigaPatchDoesNotMergeIntoForestTouchingSnowAtACorner() {
        // 8x8 rainforest; a 2-cell taiga patch at (3,3)-(4,3); grove touching the patch only diagonally at (5,4).
        int n = 8;
        byte[] b = new byte[n * n];
        java.util.Arrays.fill(b, (byte) BiomeId.TEMPERATE_RAINFOREST.ordinal());
        b[3 * n + 3] = b[3 * n + 4] = (byte) BiomeId.TAIGA.ordinal();
        b[4 * n + 5] = (byte) BiomeId.GROVE.ordinal();
        Biomes.mergeTinyPatches(b, n);
        assertEquals(BiomeId.TAIGA, BiomeId.byId(b[3 * n + 4]), "taiga patch merged although rainforest would touch grove");
    }
}
