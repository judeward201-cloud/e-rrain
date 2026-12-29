package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Ice cuts the last stretch of a cold mountain valley below the sea (G1.9.15.1): seed 7, across the border x = 24576. */
class FjordTest {
    private static final long SEED = 7;

    private static List<ContinentalPlan.Segment> segments(GenSettings s) {
        return ContinentalPlan.segmentsNear(new WorldNoise(SEED, s)::plan, 24000, -22500, 26200, -20500);
    }

    @Test
    void coldMountainCoastGetsAFjordTheSameOnBothSidesOfABorder() {
        WorldNoise wn = new WorldNoise(SEED, GenSettings.DEFAULT);
        RegionMaps a = RegionPipeline.generate(wn, GenSettings.DEFAULT, 2, -3), b = RegionPipeline.generate(wn, GenSettings.DEFAULT, 3, -3);
        int under = 0, shared = 0, differ = 0;
        double deepest = 0;
        for (ContinentalPlan.Segment sg : segments(GenSettings.DEFAULT)) {
            for (int k = 0; k < ContinentalPlan.CARVE_PIECES; k++) {
                if (!sg.fjord(k)) continue;
                int q = (2 * k + 1) * ContinentalPlan.CARVE_STEP / 2;
                double x = sg.path()[2 * q], z = sg.path()[2 * q + 1];
                int ca = cell(a, x, z), cb = cell(b, x, z);
                for (RegionMaps m : new RegionMaps[]{a, b}) {
                    int c = cell(m, x, z);
                    if (c < 0) continue;
                    under++;
                    deepest = Math.min(deepest, m.height[c]);
                    assertTrue(m.height[c] < 0, "the sea reaches " + x + "," + z + ": " + m.height[c]);
                    assertEquals(0, m.river[c], "no river in the fjord");
                }
                if (ca < 0 || cb < 0) continue;
                // The whole width, shore to shore.
                for (int d = -12; d <= 12; d++) {
                    int i = cell(a, x, z + 32 * d), j = cell(b, x, z + 32 * d);
                    if (i < 0 || j < 0) continue;
                    shared++;
                    if (a.height[i] <= 0 != b.height[j] <= 0) differ++;
                }
            }
        }
        assertTrue(under > 30, "fjord pieces: " + under);
        assertTrue(deepest < -40, "deep: " + deepest);
        assertTrue(shared > 100, "both regions see part of it: " + shared);
        assertTrue(differ <= shared / 50, "shore differs in " + differ + " of " + shared);
    }

    private static int cell(RegionMaps m, double x, double z) {
        int i = (int) Math.floor((x - m.originX) / m.cellSize), j = (int) Math.floor((z - m.originZ) / m.cellSize);
        return i < 0 || j < 0 || i >= m.n || j >= m.n ? -1 : j * m.n + i;
    }

    @Test
    void noIceNoFjord() {
        assertTrue(segments(GenSettings.DEFAULT).stream().anyMatch(sg -> sg.fjord(0)));
        for (String k : new String[]{"glacierCarving", "globalWarmth"}) {
            GenSettings s = GenSettings.fromMap(java.util.Map.of(k, k.equals("globalWarmth") ? 0.5 : 0.0));
            for (ContinentalPlan.Segment sg : segments(s)) for (int p = 0; p < ContinentalPlan.CARVE_PIECES; p++) assertFalse(sg.fjord(p), k);
        }
    }

    /** G1.9.15.8: the fjord at (7552,3712) lay where it is 10.4 C today. Milder coasts up to about 8 C keep theirs. */
    @Test
    void warmCoastGetsNoFjordMildOneDoes() {
        assertEquals(0, cutAtMouth(7, 7552, 3712), "10.4 C");
        assertTrue(cutAtMouth(42, -17792, -5504) > 0, "4.9 C");
        assertTrue(cutAtMouth(42, -29824, -384) > 0, "7.5 C");
        assertTrue(cutAtMouth(2024, -22912, -9088) > 0, "0.7 C");
        double last = 1;
        for (double c = 0; c <= 12; c += 0.25) { // fades out, no cut-off
            double r = Fjords.reaches((c + 15) / 50);
            assertTrue(r <= last && last - r < 0.15, "at " + c + " C: " + r);
            last = r;
        }
        assertEquals(0, last);
    }

    /** Fjord pieces of the segments that end at this mouth. */
    private static int cutAtMouth(long seed, int x, int z) {
        int ends = 0, cut = 0;
        for (ContinentalPlan.Segment sg : ContinentalPlan.segmentsNear(new WorldNoise(seed, GenSettings.DEFAULT)::plan, x - 600, z - 600, x + 600, z + 600)) {
            if (sg.next() >= 0 || Math.hypot(sg.bx() - x, sg.bz() - z) > 130) continue;
            ends++;
            for (int k = 0; k < ContinentalPlan.CARVE_PIECES; k++) if (sg.fjord(k)) cut++;
        }
        assertTrue(ends > 0, "a river ends at " + x + "," + z);
        return cut;
    }

    @Test
    void troughIsDeepInTheMiddleWithSidesByTheRock() {
        assertEquals(-60, Fjords.profile(0, -60, 150, 0), 1e-9);
        assertTrue(Fjords.profile(75, -60, 150, 0) < -50, "flat floor");
        assertTrue(Fjords.profile(250, -60, 150, 1) > Fjords.profile(250, -60, 150, 0) + 40, "hard rock stands steeper");
    }
}
