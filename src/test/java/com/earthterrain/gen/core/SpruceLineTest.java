package com.earthterrain.gen.core;

import static com.earthterrain.gen.core.BiomeId.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Cold high ground below the snow line (G1.4.10): spruce to about -5 C, then a mix by slope and rain. */
class SpruceLineTest {
    /** Shares of a 100x100 cell patch with the same climate and shape everywhere; null is spruce. */
    static Map<BiomeId, Double> shares(double h, double t, double rain, double slope, double hollow) {
        Map<BiomeId, Double> out = new EnumMap<>(BiomeId.class);
        for (int j = 0; j < 100; j++) for (int i = 0; i < 100; i++) {
            BiomeId b = Biomes.aboveSpruce(h, t, rain, slope, hollow, i, j);
            out.merge(b == null ? TAIGA : b, 1e-4, Double::sum);
        }
        return out;
    }

    static double share(Map<BiomeId, Double> m, BiomeId b) {
        return m.getOrDefault(b, 0.0);
    }

    @Test
    void spruceClimbsToMinusFive() {
        assertEquals(1, share(shares(500, 0.27, 0.5, 0.2, 0), TAIGA), 1e-6, "-1.5 C");
        assertTrue(share(shares(500, 0.10, 0.5, 0.2, 0), TAIGA) == 0, "-10 C");
        double line = share(shares(500, 0.2, 0.5, 0.2, 0), TAIGA);
        assertTrue(line > 0.2 && line < 0.8, "patchy at the line, not a hard edge: " + line);
    }

    @Test
    void spruceClimbsHigherInHollows() {
        assertTrue(share(shares(500, 0.2, 0.5, 0.2, 40), TAIGA) > share(shares(500, 0.2, 0.5, 0.2, -40), TAIGA) + 0.5);
    }

    @Test
    void aboveItFollowsSlopeAndRain() {
        assertTrue(share(shares(500, 0.13, 0.5, 0.2, 0), MEADOW) > 0.9, "wet");
        assertTrue(share(shares(500, 0.13, 0.15, 0.2, 0), WINDSWEPT_HILLS) > 0.9, "dry");
        assertTrue(share(shares(500, 0.13, 0.5, 0.65, 0), WINDSWEPT_HILLS) > 0.9, "rough");
        assertTrue(share(shares(500, 0.13, 0.5, 1.0, 0), STONY_PEAKS) > 0.9, "steep");
        assertTrue(share(shares(500, 0.03, 0.4, 0.1, 0), ALPINE_TUNDRA) > 0.9, "gentle and coldest");
    }

    @Test
    void smallPatchesBelowTheSnowLineDontTurnToSnow() {
        int n = 20;
        byte[] b = new byte[n * n];
        java.util.Arrays.fill(b, (byte) SNOWY_SLOPES.ordinal());
        b[10 * n + 10] = (byte) MEADOW.ordinal();
        boolean[] noSnow = new boolean[n * n];
        byte[] free = b.clone();
        Biomes.mergeTinyPatches(free, n, noSnow);
        assertEquals(SNOWY_SLOPES.ordinal(), free[10 * n + 10]);
        noSnow[10 * n + 10] = true;
        Biomes.mergeTinyPatches(b, n, noSnow);
        assertEquals(MEADOW.ordinal(), b[10 * n + 10]);
    }

    @Test
    void specksOfHighGroundJoinTheirSurroundings() {
        for (BiomeId[] p : new BiomeId[][]{{WINDSWEPT_HILLS, MEADOW}, {ALPINE_TUNDRA, WINDSWEPT_HILLS}}) {
            int n = 20;
            byte[] b = new byte[n * n];
            java.util.Arrays.fill(b, (byte) p[1].ordinal());
            b[10 * n + 10] = b[10 * n + 11] = (byte) p[0].ordinal();
            Biomes.mergeTinyPatches(b, n);
            assertEquals(p[1].ordinal(), b[10 * n + 10], p[0] + " in " + p[1]);
        }
    }

    @Test
    void taigaBetweenSteppeAndRainforest() {
        int n = 20;
        byte[] b = new byte[n * n];
        for (int c = 0; c < b.length; c++) b[c] = (byte) (c % n < 10 ? COLD_STEPPE : TEMPERATE_RAINFOREST).ordinal();
        Biomes.clashStep(b, n);
        assertEquals(TAIGA.ordinal(), b[10 * n + 9]);
        assertEquals(COLD_STEPPE.ordinal(), b[10 * n + 5]);
    }
}
