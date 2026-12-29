package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.BiomeId.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;

/** Far-apart biomes keep their distance (G1.4.8.3), inside a region and across region borders. */
class BiomeGapsTest {
    static final int INNER = 128, MARGIN = 24;

    /** Regions whose biomes depend on the region and the global column. */
    static BiomeGaps.Regions world(java.util.function.BiFunction<Integer, Integer, BiomeId> biome) {
        Map<Long, RegionMaps> done = new HashMap<>();
        return (rx, rz) -> done.computeIfAbsent(rx * 1000L + rz, k -> {
            RegionMaps m = new RegionMaps(rx, rz, INNER, MARGIN, 32);
            for (int c = 0; c < m.biome.length; c++) m.biome[c] = (byte) biome.apply(rx, m.globalI(c)).ordinal();
            return m;
        });
    }

    static BiomeId at(BiomeGaps.Regions w, BiomeId b, int gi) {
        return BiomeGaps.apply(b, gi, 64, INNER, w, 0.35, 0.45, 50, 0);
    }

    static BiomeGaps.Regions row(IntFunction<BiomeId> f) {
        return world((rx, gi) -> f.apply(gi));
    }

    @Test
    void taigaKeepsAwayFromDryLand() {
        for (BiomeId dry : new BiomeId[]{DESERT, BADLANDS, SAVANNA}) {
            BiomeGaps.Regions w = row(i -> i < 40 ? dry : TAIGA);
            assertEquals(dry == SAVANNA ? FOREST : PLAINS, at(w, TAIGA, 41), dry + ": steppe first (G1.4.8.4)");
            assertEquals(FOREST, at(w, TAIGA, 39 + (dry == DESERT ? 17 : 13)), dry + " half the rule distance");
            assertEquals(TAIGA, at(w, TAIGA, 80), dry + " far off");
            assertEquals(dry, at(w, dry, 39), dry + " stays");
        }
    }

    @Test
    void spruceStaysBesideSnow() {
        BiomeGaps.Regions w = row(i -> i < 40 ? DESERT : i < 50 ? TAIGA : ALPINE_TUNDRA);
        assertEquals(PLAINS, at(w, TAIGA, 44));
        assertEquals(WINDSWEPT_FOREST, at(w, TAIGA, 48));
        assertEquals(WINDSWEPT_HILLS, BiomeGaps.apply(TAIGA, 44, 64, INNER, w, 0.22, 0.45, 50, 0), "too cold for oaks");
    }

    @Test
    void hotLandGivesWayToHighSnow() {
        BiomeGaps.Regions w = row(i -> i < 20 ? SNOWY_SLOPES : i < 60 ? FOREST : JUNGLE);
        assertEquals(SPARSE_JUNGLE, at(w, JUNGLE, 51));
        assertEquals(JUNGLE, at(w, JUNGLE, 70));
        assertEquals(MEDITERRANEAN_SCRUB, at(w, DESERT, 43));
        assertEquals(DESERT, at(w, DESERT, 60));
        BiomeGaps.Regions dry = row(i -> i < 20 ? DESERT : JUNGLE);
        assertEquals(SPARSE_JUNGLE, at(dry, JUNGLE, 36));
        assertEquals(JUNGLE, at(dry, JUNGLE, 60));
    }

    @Test
    void seesTheNeighbourRegionsDesert() {
        // Region 0 has taiga everywhere, region 1 desert everywhere: each knows nothing of the other.
        BiomeGaps.Regions w = world((rx, gi) -> rx >= 1 ? DESERT : TAIGA);
        assertEquals(FOREST, at(w, TAIGA, INNER - 1 - 16 - 16), "desert can be drawn 16 cells over the border");
        assertEquals(TAIGA, at(w, TAIGA, 60));
    }

    @Test
    void ignoresTheMarginThatIsNeverDrawn() {
        // Region 0 has a desert only in the outer part of its margin, over region 1's ground: nobody ever sees it.
        BiomeGaps.Regions w = world((rx, gi) -> rx == 0 && gi >= INNER + BiomeGaps.DRAWN ? DESERT : TAIGA);
        assertEquals(TAIGA, at(w, TAIGA, INNER - 2));
    }

    @Test
    void stripsAmongRockAreNeverDesertOrTaiga() {
        for (double t = 0; t < 1; t += 0.02) for (double r = 0; r < 1; r += 0.02) {
            BiomeId b = Biomes.landFor(t, r);
            assertTrue(b != DESERT && b != SAVANNA && b != TAIGA, b + "");
        }
    }

    static BiomeId at(BiomeGaps.Regions w, BiomeId b, int gi, double t, double r, double h) {
        return BiomeGaps.apply(b, gi, 64, INNER, w, t, r, h, 0);
    }

    /** Cells of {@code b} beside the border at cell 40 of {@code left | right}, drawn in climate t, r at height h. */
    static int belt(BiomeId left, BiomeId right, BiomeId belt, double t, double r, double h) {
        BiomeGaps.Regions w = row(i -> i < 40 ? left : right);
        int n = 0;
        while (at(w, right, 40 + n, t, r, h) == belt) n++;
        assertEquals(right, at(w, right, 40 + n, t, r, h), "one belt, then " + right);
        assertEquals(left, at(w, left, 39, t, r, h), left + " stays");
        return n;
    }

    @Test
    void openForestBetweenDenseForestAndPlains() {
        for (BiomeId dense : new BiomeId[]{BIRCH_FOREST, DARK_FOREST}) {
            int low = belt(dense, PLAINS, FOREST, 0.5, 0.3, 50);
            assertTrue(low >= 9, "at least 256 blocks: " + low);
            int high = belt(dense, PLAINS, FOREST, 0.5, 0.3, 500);
            assertTrue(high >= 3 && high < low, "narrower uphill: " + high);
        }
    }

    @Test
    void steppeBetweenForestAndDesert() {
        for (BiomeId dry : new BiomeId[]{DESERT, BADLANDS}) {
            assertTrue(belt(dry, FOREST, PLAINS, 0.5, 0.3, 50) >= 9);
            assertTrue(belt(dry, FOREST, MEDITERRANEAN_SCRUB, 0.65, 0.3, 50) >= 9);
            assertTrue(belt(dry, FOREST, SAVANNA, 0.8, 0.3, 50) >= 9);
        }
        // Birch before desert: steppe, then open forest, then birch.
        BiomeGaps.Regions w = row(i -> i < 40 ? DESERT : BIRCH_FOREST);
        assertEquals(PLAINS, at(w, BIRCH_FOREST, 48, 0.5, 0.6, 50));
        assertEquals(FOREST, at(w, BIRCH_FOREST, 56, 0.5, 0.6, 50));
        assertEquals(BIRCH_FOREST, at(w, BIRCH_FOREST, 70, 0.5, 0.6, 50));
        // Plains beside desert stay, even with birch near: no forest straight against the desert.
        BiomeGaps.Regions narrow = row(i -> i < 40 ? DESERT : i < 45 ? PLAINS : BIRCH_FOREST);
        assertEquals(PLAINS, at(narrow, PLAINS, 42, 0.5, 0.3, 50));
        assertEquals(PLAINS, at(narrow, BIRCH_FOREST, 46, 0.5, 0.6, 50));
    }

    @Test
    void sparseJungleBetweenJungleAndSavanna() {
        assertTrue(belt(JUNGLE, SAVANNA, SPARSE_JUNGLE, 0.8, 0.3, 50) >= 5, "at least 128 blocks");
    }

    @Test
    void treelessBeltBelowTheSnowfields() {
        assertEquals(2, belt(TAIGA, SNOWY_SLOPES, MEADOW, 0.2, 0.45, 800));
        assertEquals(2, belt(TAIGA, SNOWY_SLOPES, ALPINE_TUNDRA, 0.2, 0.2, 800), "tundra only where dry");
        for (BiomeId white : new BiomeId[]{GROVE, SNOWY_TAIGA}) assertEquals(2, belt(white, SNOWY_SLOPES, SNOWY_PLAINS, 0.2, 0.45, 800), "no green strip between two snowy biomes (G1.4.8.6)");
    }

    @Test
    void beltsReachOverRegionBorders() {
        BiomeGaps.Regions w = world((rx, gi) -> rx >= 1 ? BIRCH_FOREST : PLAINS);
        assertEquals(FOREST, at(w, PLAINS, INNER - 1 - 16 - 5, 0.5, 0.3, 50), "birch can be drawn 16 cells over the border");
        assertEquals(PLAINS, at(w, PLAINS, 60, 0.5, 0.3, 50));
    }
}
