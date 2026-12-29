package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** A worn volcano across region borders (G4.1.1.1): the shield of seed 777 at (-10670, 14858), 3131 in radius. */
@Tag("slow")
class VolcanoSeamTest {
    private static final WorldNoise WN = new WorldNoise(777, GenSettings.DEFAULT);

    @Test
    void regionsAgreeAcrossAVolcano() {
        RegionMaps a = RegionPipeline.generate(WN, GenSettings.DEFAULT, -2, 1);
        for (boolean x : new boolean[] {true, false}) {
            RegionMaps b = x ? RegionPipeline.generate(WN, GenSettings.DEFAULT, -1, 1) : RegionPipeline.generate(WN, GenSettings.DEFAULT, -2, 2);
            float[] pre = RegionSeamTest.diffs(a, b, a.preHeight, b.preHeight, x), h = RegionSeamTest.diffs(a, b, a.height, b.height, x);
            assertEquals(0, pre[pre.length - 1], "before erosion");
            assertTrue(RegionSeamTest.q(h, 0.99) < 20, RegionSeamTest.report("height", h));
        }
    }

    /** The island of seed 777 at (6863, 13970) lies over a region border and sinks while it wears (G4.1.1.2). */
    @Test
    void regionsAgreeAcrossAnIsland() {
        RegionMaps a = RegionPipeline.generate(WN, GenSettings.DEFAULT, 0, 1), b = RegionPipeline.generate(WN, GenSettings.DEFAULT, 1, 1);
        float[] pre = RegionSeamTest.diffs(a, b, a.preHeight, b.preHeight, true), h = RegionSeamTest.diffs(a, b, a.height, b.height, true);
        assertEquals(0, pre[pre.length - 1], "before erosion");
        assertTrue(RegionSeamTest.q(h, 0.99) < 10, RegionSeamTest.report("height", h));
        // Its streams have cut bays: the coast is far longer than that of the younger island at (10195, 11108).
        double old = ragged(a, 6863, 13970, 2300), young = ragged(b, 10195, 11108, 1900);
        assertTrue(old > 1.2 * young, "coast over that of a circle: " + old + " against " + young);
    }

    /** The young hotspot shield of seed 8675309 at (-29123, -37489) and the older one at (-33495, -34627) lie over region borders (G4.1.1.4). */
    @Test
    void regionsAgreeAcrossAHotspotOnLand() {
        WorldNoise wn = new WorldNoise(8675309, GenSettings.DEFAULT);
        assertEquals(2, wn.volcanoes.in(-34000, -38000, -29000, -34000).stream().filter(v -> v.source() == Volcanoes.Source.HOTSPOT && !v.sea()).count());
        RegionMaps a = RegionPipeline.generate(wn, GenSettings.DEFAULT, -4, -5);
        for (boolean x : new boolean[] {true, false}) {
            RegionMaps lo = x ? RegionPipeline.generate(wn, GenSettings.DEFAULT, -5, -5) : a, hi = x ? a : RegionPipeline.generate(wn, GenSettings.DEFAULT, -4, -4);
            float[] pre = RegionSeamTest.diffs(lo, hi, lo.preHeight, hi.preHeight, x), h = RegionSeamTest.diffs(lo, hi, lo.height, hi.height, x);
            assertEquals(0, pre[pre.length - 1], "before erosion");
            assertTrue(RegionSeamTest.q(h, 0.99) < 20, RegionSeamTest.report("height", h));
        }
    }

    /** Length of the coast round a point over that of a circle of the same area. */
    private static double ragged(RegionMaps m, double x, double z, double reach) {
        int area = 0, edge = 0;
        for (int j = 1; j < m.n - 1; j++) for (int i = 1; i < m.n - 1; i++) {
            int c = j * m.n + i;
            if (m.height[c] <= 0 || Math.hypot((m.globalI(c) + 0.5) * m.cellSize - x, (m.globalJ(c) + 0.5) * m.cellSize - z) > reach) continue;
            area++;
            for (int d : new int[] {1, -1, m.n, -m.n}) if (m.height[c + d] <= 0) edge++;
        }
        return edge / (2 * Math.sqrt(Math.PI * area));
    }
}
