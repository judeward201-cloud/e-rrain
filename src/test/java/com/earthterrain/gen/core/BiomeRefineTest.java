package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.BiomeId.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Map biome checked against the column's ground and water (G1.4.7.1-4). */
class BiomeRefineTest {
    static final int DRY = Integer.MIN_VALUE;

    @Test
    void dryRiverNeedsLand() {
        assertTrue(Biomes.needsLand(RIVER, 120, DRY, false));
        assertFalse(Biomes.needsLand(RIVER, 60, 63, true));
    }

    @Test
    void shoresAndSea() {
        assertEquals(OCEAN, Biomes.refine(BEACH, 48, 63, false, 0.5, 0.1));
        assertNull(Biomes.refine(BEACH, 61, 63, false, 0.5, 0.1));
        assertEquals(BEACH, Biomes.refine(OCEAN, 66, DRY, false, 0.5, 0.1));
        assertTrue(Biomes.needsLand(BEACH, 80, DRY, false));
        assertTrue(Biomes.needsLand(OCEAN, 90, DRY, false));
    }

    /** Any dry ground up to y70 loses a sea biome, also right at the water (y62-64, G1.4.16). */
    @Test
    void noSeaOnDryGround() {
        for (BiomeId b : BiomeId.values()) for (int y = 62; y <= 70; y++) {
            if (!b.isOcean()) continue;
            assertEquals(BEACH, Biomes.refine(b, y, DRY, false, 0.5, 0.1), b + " y" + y);
            assertEquals(STONY_SHORE, Biomes.refine(b, y, DRY, false, 0.5, 0.8), b + " y" + y);
        }
        assertNull(Biomes.refine(OCEAN, 61, 62, false, 0.5, 0.1));
    }

    /** River water freezes where snow may lie: a tundra climate, or cold and above the snow line; once down a river, never back (G1.4.15). */
    @Test
    void riverFreezesOnceDownItsCourse() {
        assertEquals(FROZEN_RIVER, Biomes.river(0, 0.19, 0.65));
        assertEquals(RIVER, Biomes.river(0, 0.21, 0.65));
        assertEquals(RIVER, Biomes.river(700, 0.4, 0.65)); // cold by height alone, below the snow line
        assertEquals(FROZEN_RIVER, Biomes.river(740, 0.4, 0.65));
        assertEquals(RIVER, Biomes.river(740, 0.9, 0.65)); // high but hot
        for (double tsl = 0; tsl <= 1; tsl += 0.01) {
            boolean open = false;
            for (int y = 1400; y >= 0; y--) {
                boolean now = Biomes.river(y, tsl, 0.65) == RIVER;
                assertTrue(now || !open, "frozen again at " + y + " for " + tsl);
                open = now;
            }
        }
    }

    @Test
    void lowPeaksNeedLand() {
        assertTrue(Biomes.needsLand(STONY_PEAKS, 90, DRY, false));
        assertFalse(Biomes.needsLand(STONY_PEAKS, 200, DRY, false));
    }

    @Test
    void jungleNextToForestSteps() {
        int n = 3;
        byte[] b = new byte[n * n];
        for (int c = 0; c < b.length; c++) b[c] = (byte) SPARSE_JUNGLE.ordinal();
        b[4] = (byte) JUNGLE.ordinal();
        b[3] = (byte) FOREST.ordinal();
        assertEquals(1, Biomes.jungleEdge(b, n));
        assertEquals(SPARSE_JUNGLE, BiomeId.byId(b[4]));
    }
}
