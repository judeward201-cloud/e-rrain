package com.earthterrain.gen.chunk;

import static com.earthterrain.gen.core.BiomeId.*;
import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.BiomeId;
import java.util.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The audit's json rules on small hand-made grids (G1.4.8.1). Step 32: one sample is one cell. */
class BiomeRulesTest {
    static BiomeRules rules;

    @BeforeAll static void load() throws Exception { rules = BiomeRules.load(); }

    static BiomeRules.Grid grid(int w, int h, int step, BiomeId fill) {
        BiomeId[] b = new BiomeId[w * h];
        Arrays.fill(b, fill);
        int[] y = new int[w * h];
        Arrays.fill(y, 80);
        return new BiomeRules.Grid(b, y, new boolean[w * h], w, 0, 0, step);
    }

    static void rect(BiomeRules.Grid g, int x, int z, int w, int h, BiomeId b) {
        for (int j = z; j < z + h; j++) for (int i = x; i < x + w; i++) g.b()[j * g.w() + i] = b;
    }

    static BiomeRules.Hit only(List<BiomeRules.Hit> hits, String rule) {
        List<BiomeRules.Hit> m = hits.stream().filter(h -> h.rule().startsWith(rule)).toList();
        assertEquals(1, m.size(), rule + " in " + hits);
        return m.get(0);
    }

    /** Desert, then {@code gap} cells of forest, then taiga. */
    static BiomeRules.Grid desertTaiga(int gap) {
        BiomeRules.Grid g = grid(80, 10, 32, FOREST);
        rect(g, 0, 0, 10, 10, DESERT);
        rect(g, 10 + gap, 0, 70 - gap, 10, TAIGA);
        return g;
    }

    @Test void distanceWarnsBelowMinimumAndErrorsBelowHalf() {
        assertTrue(rules.separation(desertTaiga(32)).isEmpty(), "1024 blocks is enough");
        BiomeRules.Hit warn = only(rules.separation(desertTaiga(31)), "2 distance desert|taiga");
        assertFalse(warn.error());
        assertEquals(1, warn.places());
        assertEquals(10, warn.samples());
        assertTrue(warn.example().contains("gap 992"), warn.example());
        assertFalse(only(rules.separation(desertTaiga(16)), "2 distance").error(), "512 is half, not below");
        assertTrue(only(rules.separation(desertTaiga(15)), "2 distance").error());
    }

    @Test void distanceIsStraightLineAndFindsTargetsAboveAndBelow() {
        for (int tz : new int[]{0, 40}) {
            BiomeRules.Grid g = grid(41, 41, 32, FOREST);
            rect(g, 20, 20, 1, 1, DESERT);
            rect(g, 5, tz, 1, 1, TAIGA); // 15 across, 20 up or down: 25 cells, 24 between
            assertTrue(only(rules.separation(g), "2 distance desert|taiga").example().contains("gap 768"));
        }
    }

    @Test void wildcardMatchesEverySnowyBiome() {
        BiomeRules.Grid g = grid(60, 5, 32, FOREST);
        rect(g, 0, 0, 5, 5, DESERT);
        rect(g, 25, 0, 35, 5, SNOWY_SLOPES);
        assertTrue(only(rules.separation(g), "2 distance desert|snowy_*").error()); // 640 < 768
    }

    @Test void patchSizes() {
        BiomeRules.Grid g = grid(80, 80, 32, FOREST);
        rect(g, 5, 5, 6, 8, BIRCH_FOREST);    // 48 cells: error
        rect(g, 30, 5, 7, 7, BIRCH_FOREST);   // 49: warn
        rect(g, 5, 40, 16, 16, BIRCH_FOREST); // 256: fine
        rect(g, 50, 5, 3, 3, SWAMP);          // belt, 9 cells: warn
        rect(g, 60, 5, 7, 1, SWAMP);          // 7: error
        rect(g, 0, 70, 3, 3, BIRCH_FOREST);   // touches the scan edge: unknown size
        List<BiomeRules.Hit> hits = rules.patches(g);
        assertEquals(4, hits.size(), hits.toString());
        for (String r : new String[]{"4 patch BIRCH_FOREST < 49", "4 patch SWAMP < 8"}) assertTrue(only(hits, r).error());
        for (String r : new String[]{"4 patch BIRCH_FOREST < 244", "4 patch SWAMP < 20"}) assertFalse(only(hits, r).error());
    }

    @Test void smallIslandInTheSeaIsNoStray() {
        BiomeRules.Grid g = grid(20, 20, 32, OCEAN);
        rect(g, 5, 5, 4, 4, FOREST);
        assertTrue(rules.patches(g).isEmpty());
    }

    @Test void islandOfFarClimateIsAnErrorAtAnySize() {
        BiomeRules.Grid g = grid(60, 60, 32, TAIGA);
        rect(g, 10, 10, 30, 30, DESERT);
        assertTrue(only(rules.patches(g), "4 island DESERT").error());
        rect(g, 40, 10, 1, 1, SAVANNA); // a near climate touches it: no island
        assertTrue(rules.patches(g).stream().noneMatch(h -> h.rule().contains("island DESERT")));
    }

    @Test void transitionNeedsItsMiddleBelt() {
        for (int belt : new int[]{3, 4}) {
            BiomeRules.Grid g = grid(40, 5, 32, SNOWY_TAIGA);
            rect(g, 0, 0, 10, 5, TAIGA);
            rect(g, 10 + belt, 0, 30 - belt, 5, SNOWY_PLAINS);
            List<BiomeRules.Hit> hits = rules.transitions(g);
            if (belt == 4) { assertTrue(hits.isEmpty(), hits.toString()); continue; }
            assertFalse(only(hits, "5 transition boreal_to_tundra_lowland").error());
            Arrays.fill(g.y(), 400);
            assertTrue(rules.transitions(g).isEmpty(), "lowland rule only");
        }
    }

    @Test void beltsTooFarFromWater() {
        BiomeRules.Grid g = grid(30, 30, 32, FOREST);
        for (int j = 0; j < 30; j++) g.water()[j * 30 + 10] = true;
        rect(g, 11, 0, 2, 30, BEACH); // 64 from water: one step past 48, could still be inside
        assertTrue(rules.transitions(g).isEmpty());
        rect(g, 13, 10, 1, 3, BEACH);
        assertEquals(3, only(rules.transitions(g), "5 belt coast_belt").samples());
        rect(g, 20, 20, 2, 2, FLOODPLAIN_FOREST);
        assertEquals(4, only(rules.transitions(g), "5 belt river_corridor").samples());
    }

    @Test void sharesOfLand() {
        BiomeRules.Grid g = grid(101, 100, 256, OCEAN); // the sea doesn't count
        rect(g, 0, 0, 50, 100, FOREST);
        rect(g, 0, 0, 50, 20, DESERT);
        rect(g, 0, 20, 50, 10, TAIGA);
        assertEquals(20, rules.shareTable(g).get("desert")[0], 1e-9);
        List<BiomeRules.Hit> hits = rules.shares(g);
        assertTrue(only(hits, "6 share desert").example().startsWith("20.0%"));
        assertTrue(only(hits, "6 share temperate_forest_all").example().startsWith("70.0%"));
        assertTrue(hits.stream().noneMatch(h -> h.rule().contains("taiga_all")), "10% is inside 8-25");
        assertTrue(rules.shares(grid(50, 50, 32, DESERT)).isEmpty(), "scan too small");
    }
}
