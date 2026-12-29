package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;

/** How snow lies on the land and melts off it (G2.2.2.8). */
class GroundSnowTest {
    private static GroundSnow.Land land(int cx, int cz, IntBinaryOperator height) {
        int s = GroundSnow.SIDE, m = GroundSnow.MARGIN;
        int[] h = new int[s * s];
        for (int i = 0; i < h.length; i++) h[i] = height.applyAsInt(cx * 16 + i % s - m, cz * 16 + i / s - m);
        return GroundSnow.land(h, cx * 16, cz * 16);
    }

    private static int layers(GroundSnow.Land l, int k, double tempC, double cm, double precip) {
        return GroundSnow.layers(GroundSnow.depth(tempC, cm, precip, l.warm()[k], l.hold()[k], false, 3));
    }

    private static double mean(float[] f) {
        double s = 0;
        for (float v : f) s += v;
        return s / f.length;
    }

    @Test
    void aMeadowIsCoveredWithoutGaps() {
        for (int c = -20; c < 20; c++) {
            GroundSnow.Land l = land(c, 3, (x, z) -> 70 + (x >> 5));
            for (int k = 0; k < 256; k++) {
                assertTrue(layers(l, k, -4, 0, 0.5) >= 1, "first snowfall");
                int deep = layers(l, k, -4, 22, 0);
                assertTrue(deep >= 2 && deep <= 4, "deep pack: " + deep);
                assertEquals(0, layers(l, k, -10, 0, 0), "dry cold lays none");
                assertEquals(0, layers(l, k, 3, 30, 1), "none above freezing");
            }
        }
    }

    @Test
    void driftsInHollowsAndLeeSidesThinOnRidges() {
        GroundSnow.Land l = land(0, 0, (x, z) -> 100 - Math.abs(x - 8)); // runs north-south, wind from the west
        int row = 8 * 16;
        assertTrue(l.hold()[row + 8] < 0.85, "blown thin on top: " + l.hold()[row + 8]);
        assertTrue(l.hold()[row + 15] > l.hold()[row + 1] + 0.5, "more on the lee side");
        GroundSnow.Land hollow = land(0, 0, (x, z) -> 100 + Math.min(6, Math.max(Math.abs(x - 8), Math.abs(z - 8))));
        assertTrue(hollow.hold()[row + 8] > 1.5, "a hollow fills up: " + hollow.hold()[row + 8]);
        assertTrue(layers(hollow, row + 8, -5, 30, 0) > layers(l, row + 8, -5, 30, 0) + 1);
    }

    @Test
    void cliffsAreBareButNotTheFootOfAWall() {
        GroundSnow.Land cliff = land(0, 0, (x, z) -> 100 + 4 * x);
        assertEquals(0, layers(cliff, 100, -10, 50, 1));
        GroundSnow.Land wall = land(0, 0, (x, z) -> x == 8 ? 104 : 100);
        for (int x = 0; x < 16; x++) if (x != 8) assertTrue(layers(wall, 128 + x, -5, 10, 1) >= 1, "bare beside the wall at " + x);
    }

    @Test
    void theSameOnBothSidesOfAChunkBorder() {
        IntBinaryOperator hills = (x, z) -> (int) (100 + 9 * Math.sin(x / 11.0) + 7 * Math.cos(z / 13.0));
        for (int c = -5; c < 5; c++) {
            GroundSnow.Land a = land(c, 0, hills), b = land(c + 1, 0, hills);
            for (int z = 0; z < 16; z++) {
                assertTrue(Math.abs(a.hold()[z * 16 + 15] - b.hold()[z * 16]) < 0.4, "hold");
                assertTrue(Math.abs(a.warm()[z * 16 + 15] - b.warm()[z * 16]) < 0.4, "warm");
            }
        }
    }

    @Test
    void theEdgeThinsOutToOneLayer() {
        int last = 3;
        for (double t = -4; t < 1; t += 0.05) {
            int n = GroundSnow.layers(GroundSnow.depth(t, 40, 0, 0, 1, false, 3));
            assertTrue(n == last || n == last - 1, "steps of one layer");
            last = n;
            if (t < 0.4) assertTrue(n >= 1, "snow up to the line at " + t);
        }
        assertEquals(0, last);
    }

    @Test
    void warmBiomesGetSnowOnlyInARealColdSnap() {
        // G1.4.7.9: seed 777 (-5840,-480), savanna, winter low +1 °C while it snows.
        assertEquals(0, GroundSnow.depth(1, 0, 0.1, -2.2, 1, true, 8));
        assertEquals(0, GroundSnow.depth(0, 0, 0.1, 0, 1, true, 8));
        assertEquals(1, GroundSnow.layers(GroundSnow.depth(-3, 0, 0.1, 0, 1, true, 8)));
    }

    @Test
    void permanentSnowMatchesAWinterPackAndThinsToTheBorder() {
        assertEquals(GroundSnow.layers(GroundSnow.depth(-5, 14, 0, 0, 1, false, 3)), GroundSnow.layers(GroundSnow.permanentDepth(1, 1)));
        assertEquals(1, GroundSnow.layers(GroundSnow.permanentDepth(1.5, 0.5)), "one layer at the biome's border");
        assertEquals(0, GroundSnow.layers(GroundSnow.permanentDepth(0, 1)), "cliffs are bare");
    }

    @Test
    void meltsSunnyAndThinFirstAndTogether() {
        GroundSnow.Land south = land(0, 0, (x, z) -> 100 - z / 2), north = land(0, 0, (x, z) -> 100 + z / 2);
        assertTrue(mean(south.warm()) > mean(north.warm()) + 0.8);
        assertTrue(mean(south.order()) < mean(north.order()) - 0.1);
        // One round at 9 °C takes exactly one layer everywhere; halfway, what is gone lies together, not as salt and pepper.
        GroundSnow.Land hills = land(0, 0, (x, z) -> (int) (100 + 5 * Math.sin(x / 7.0) + 5 * Math.cos(z / 8.0)));
        int[] lost = new int[256];
        int borders = 0, half = 0;
        for (int s = 0; s < GroundSnow.ROUND; s++) {
            int gone = 0;
            for (int k = 0; k < 256; k++) {
                if (GroundSnow.melts(s, hills.order()[k], 9)) lost[k]++;
                gone += lost[k];
            }
            if (half == 0 && gone > 100) {
                half = gone;
                for (int k = 0; k < 256; k++) if ((k & 15) < 15 && lost[k] != lost[k + 1]) borders++;
            }
        }
        for (int v : lost) assertEquals(1, v);
        assertTrue(borders < 60, "random columns would give ~120: " + borders);
        assertEquals(0, rounds(0.9), "not below 1 °C");
        assertTrue(rounds(2) > 15 && rounds(2) < 35, "a quarter of the rounds at 2 °C: " + rounds(2));
    }

    /** Layers of a cleared column on flat ground at -5 °C, at most 3. */
    private static int again(ClearedColumns c, int k, double cm, double precip) {
        return GroundSnow.layers(GroundSnow.depthAgain(-5, cm, precip, 0, 1, false, 3, c.oldCm(k), c.left(k)));
    }

    @Test
    void clearedSnowComesBackOnlyFromNewSnow() {
        ClearedColumns c = new ClearedColumns();
        c.clear(7, 0, 25);
        c = new ClearedColumns(c.packed()); // saved and loaded
        assertTrue(c.has(7) && !c.has(8));
        assertEquals(0, again(c, 7, 25, 0), "nothing fell");
        assertEquals(0, again(c, 7, 25.3, 0), "hardly anything fell");
        assertEquals(1, again(c, 7, 25, 0.3), "it is snowing");
        assertEquals(1, again(c, 7, 26, 0), "it snowed while the chunk was away");
        assertEquals(1, again(c, 7, 31, 0), "not back to the old depth");
        assertEquals(2, again(c, 7, 40, 0));
        assertEquals(3, again(c, 7, 80, 0), "no deeper than around it");
        assertEquals(0, GroundSnow.depthAgain(3, 80, 1, 0, 1, false, 3, 25, 0), "none above freezing");
    }

    @Test
    void partlyClearedSnowGrowsOnFromWhatIsLeft() {
        ClearedColumns c = new ClearedColumns();
        c.clear(255, 1, 25);
        assertEquals(1, again(c, 255, 25, 0));
        assertEquals(1, again(c, 255, 26, 0.3));
        assertEquals(2, again(c, 255, 33, 0));
        assertEquals(3, again(c, 255, 60, 0));
    }

    @Test
    void theOldSnowpackIsForgottenAsItMelts() {
        ClearedColumns c = new ClearedColumns();
        c.clear(0, 0, 25);
        assertTrue(!c.settle(k -> 30), "more snow changes nothing");
        assertEquals(25, c.oldCm(0));
        assertTrue(c.settle(k -> 5));
        assertEquals(0, again(c, 0, 5, 0));
        assertEquals(1, again(c, 0, 8, 0), "snow after a thaw is new");
        assertTrue(c.settle(k -> 0) && c.isEmpty());
        c.clear(3, 0, Double.NaN); // cleared before the weather ran: what lies at the first look is old
        assertTrue(c.settle(k -> 12));
        assertEquals(12, c.oldCm(3));
    }

    @Test
    void clearedMarksSurviveSavingAtTheirLimits() {
        ClearedColumns c = new ClearedColumns();
        c.clear(255, 8, Double.NaN); // largest pack number: fills the top bit of the saved int
        c.clear(0, 0, 0);
        ClearedColumns d = new ClearedColumns(c.packed());
        assertEquals(c.oldCm(255), d.oldCm(255));
        assertEquals(8, d.left(255));
        assertEquals(0, d.oldCm(0));
        assertTrue(c.packed().anyMatch(p -> p < 0), "uses the sign bit");
        d.clear(255, 2, 40); // cleared again: the newer mark counts
        assertEquals(40, d.oldCm(255));
        assertEquals(2, d.left(255));
    }

    private static int rounds(double tempC) {
        int n = 0;
        for (long s = 0; s < 100L * GroundSnow.ROUND; s++) if (GroundSnow.melts(s, 0.5, tempC)) n++;
        return n;
    }
}
