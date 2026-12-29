package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Regions know the rivers and ice that come in from far outside them (G1.5.5.36, {@link RegionPipeline#REACH}). */
@Tag("slow")
class BorderInflowTest {
    private static final GenSettings GS = GenSettings.DEFAULT;

    /** Seed 42 (8198,8036): the river stood at 226 in one region and its bed at 257 in the next, with a flow of 985 against 55 (670 since G1.9.37 moved the hills by the sea). */
    @Test
    void theRiverGoesOnOverTheBorder() {
        WorldNoise wn = new WorldNoise(42, GS);
        RegionMaps a = RegionPipeline.generate(wn, GS, 0, 0), b = RegionPipeline.generate(wn, GS, 1, 0);
        for (int gi = 254; gi <= 257; gi++) {
            int best = -1;
            for (int gj = 246; gj <= 256; gj++) if (best < 0 || a.flow[a.index(gi, gj)] > a.flow[a.index(gi, best)]) best = gj;
            int p = a.index(gi, best), q = b.index(gi, best);
            assertTrue(a.flow[p] > 600, "the river is gone at cell " + gi + ": " + a.flow[p]);
            assertEquals(a.height[p], b.height[q], 8, "bed at cell " + gi + "," + best);
            assertTrue(b.flow[q] > a.flow[p] / 2 && b.flow[q] < a.flow[p] * 2, "flow " + a.flow[p] + " against " + b.flow[q]);
        }
    }

    /** A region is the same whether it is the first one made or its neighbours, which share its ground tiles, came before it. */
    @Test
    void buildOrderDoesNotMatter() {
        WorldNoise one = new WorldNoise(42, GS), two = new WorldNoise(42, GS);
        RegionMaps first = RegionPipeline.generate(one, GS, 0, 0);
        RegionPipeline.generate(two, GS, 1, 1);
        RegionPipeline.generate(two, GS, -1, 0);
        RegionMaps later = RegionPipeline.generate(two, GS, 0, 0);
        assertArrayEquals(first.height, later.height);
        assertArrayEquals(first.flow, later.flow);
        assertArrayEquals(first.receiver, later.receiver);
        assertArrayEquals(first.lakeSurface, later.lakeSurface);
        assertArrayEquals(first.biome, later.biome);
    }

    /** The finished maps have the same size as ever, and no receiver points out of them. */
    @Test
    void theRingIsCutOff() {
        RegionMaps m = RegionPipeline.generate(new WorldNoise(777, GS), GS, 0, 0);
        assertEquals(GS.marginCells(), m.margin);
        assertEquals(GS.cellsPerRegion() + 2 * GS.marginCells(), m.n);
        for (int c = 0; c < m.n * m.n; c++) {
            int r = m.receiver[c];
            if (r < 0) continue;
            assertTrue(Math.abs(r % m.n - c % m.n) <= 1 && Math.abs(r / m.n - c / m.n) <= 1, "cell " + c + " drains into " + r);
        }
    }

    /** Idle cells take no part in the drainage; the far side of the valley drains as before. */
    @Test
    void idleCellsAreLeftOut() {
        int n = 64;
        float[] h = new float[n * n];
        for (int c = 0; c < h.length; c++) h[c] = 10 + 3 * Math.abs(c % n - 40) + (c / n) * 0.5f; // a valley at column 40, a slope down to row 0
        boolean[] idle = new boolean[n * n];
        for (int c = 0; c < h.length; c++) idle[c] = c % n < 8;
        Drainage all = Drainage.compute(h, n), some = Drainage.compute(h, n, null, idle);
        assertTrue(some.order.length < all.order.length);
        assertEquals(some.order.length, Arrays.stream(some.order).distinct().count());
        for (int c = 0; c < h.length; c++) {
            if (idle[c]) assertEquals(-1, some.receiver[c]);
            else if (c % n > 40) assertEquals(all.receiver[c], some.receiver[c], "cell " + c);
        }
    }
}
