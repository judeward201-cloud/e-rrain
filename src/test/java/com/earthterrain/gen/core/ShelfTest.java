package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** The shelf in front of a coast (G1.9.38). */
class ShelfTest {
    @Test
    void depthFallsSlowlyThenSteeply() {
        double last = 0;
        for (double t = 0; t < 4; t += 0.01) {
            double d = Shelf.depth(t);
            assertTrue(d >= last && d - last < 6, "step at " + t);
            last = d;
        }
        assertEquals(Shelf.EDGE, Shelf.depth(1), 0.01);
        assertEquals(Shelf.FOOT, last, 0.01);
    }

    @Test
    void widthFollowsRockAndRange() {
        assertTrue(Shelf.width(0.5, 0) > Shelf.width(1.1, 0) && Shelf.width(1.1, 0) > Shelf.width(1.6, 0), "softer rock, wider shelf");
        assertTrue(Shelf.width(1.6, 0) > 300);
        assertEquals(Shelf.STEEP, Shelf.width(0.5, 1), 0.01, "a range goes on down under the sea");
    }

    @Test
    void nearestWeighsWidths() {
        int e = 40;
        int[] of = new int[e * e];
        double[] w = new double[e * e];
        Arrays.fill(of, -1);
        int a = 20 * e + 5, b = 20 * e + 35;
        of[a] = a; w[a] = 100;
        of[b] = b; w[b] = 200;
        Shelf.nearest(of, w, e);
        assertEquals(a, of[20 * e + 14]);
        assertEquals(b, of[20 * e + 16]); // 11 cells of 100 against 19 of 200
    }

    @Test
    void onlyRaisesTheSeaFloorAndFitsTheNextRegion() {
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(42, s);
        RegionMaps a = base(wn, s, 0), b = base(wn, s, 1);
        float[] old = a.height.clone();
        Shelf.apply(a, wn, new RockField(wn));
        Shelf.apply(b, wn, new RockField(wn));
        assertArrayEquals(old, a.bare, "the floor without the shelf is kept: the shoreline is drawn from it");
        int raised = 0, n = a.n;
        for (int c = 0; c < old.length; c++) {
            assertTrue(a.height[c] >= old[c], "never lower");
            if (old[c] > -3) assertEquals(old[c], a.height[c], "land and shallows stay");
            assertTrue(old[c] > 0 || a.height[c] <= Math.max(old[c], -2.5), "no new land");
            int i = c % n, j = c / n;
            if (i > 0 && i < n - 1 && j > 0 && j < n - 1 && (old[c - 1] > 0 || old[c + 1] > 0 || old[c - n] > 0 || old[c + n] > 0)) assertTrue(old[c] > -20 && old[c] == a.height[c] || old[c] <= -20, "cells beside land stay, but for notches");
            if (a.height[c] > old[c] + 10) raised++;
        }
        assertTrue(raised > 500, "raised " + raised);
        // Both regions cover the cells round their border: there they must agree.
        double off = 0, most = 0;
        int cells = 0;
        for (int gj = 0; gj < a.inner; gj++) for (int gi = a.inner - 10; gi < a.inner + 10; gi++) {
            float x = a.height[a.index(gi, gj)], y = b.height[b.index(gi, gj)];
            if (x > 0) continue;
            off += Math.abs(x - y);
            most = Math.max(most, Math.abs(x - y));
            cells++;
        }
        assertTrue(cells > 100, "sea at the border: " + cells);
        assertTrue(off / cells < 0.2 && most < 10, "mean difference " + off / cells + ", most " + most);
    }

    /** G1.9.39: land that slid off into deep water beside the old coast is no fjord, and the shelf goes on past it. */
    @Test
    void onlyTroughsThatReachInlandCutTheShelf() {
        GenSettings s = GenSettings.DEFAULT;
        RegionMaps m = new RegionMaps(0, 0, s.cellsPerRegion(), s.marginCells(), s.cellSize());
        int n = m.n, coast = 60;
        for (int c = 0; c < n * n; c++) m.height[c] = m.preHeight[c] = c / n < coast ? -150 : 40;
        for (int i = 30; i < 34; i++) m.height[coast * n + i] = -70; // a stretch of shore slid off
        for (int j = coast; j < coast + 12; j++) m.height[j * n + 100] = -40; // a glacier's trough
        int[] t = Shelf.troughs(m, java.util.List.of());
        for (int c = 0; c < n * n; c++) assertEquals(c % n == 100 && c / n >= coast && c / n < coast + 12, t[c] == c, "cell " + c % n + "," + c / n);

        Shelf.apply(m, new WorldNoise(42, s), new RockField(new WorldNoise(42, s)));
        int out = coast - 6;
        assertTrue(m.height[out * n + 31] > -60, "a shelf before the shore that slid off: " + m.height[out * n + 31]);
        assertTrue(m.height[out * n + 100] < m.height[out * n + 31] - 10, "less of it before the fjord: " + m.height[out * n + 100]);
    }

    /** G1.9.42: a deep cell right at the shore is lifted to the floor round it; at a fjord, a river mouth or in shallow water it stays. */
    @Test
    void notchesAtTheShoreAreEvenedOut() {
        GenSettings s = GenSettings.DEFAULT;
        RegionMaps m = new RegionMaps(0, 0, s.cellsPerRegion(), s.marginCells(), s.cellSize());
        int n = m.n, coast = 60, by = coast - 1;
        for (int c = 0; c < n * n; c++) m.height[c] = m.preHeight[c] = c / n < coast ? -12 : 40;
        int notch = by * n + 40, mouth = by * n + 70, fjord = by * n + 100, dip = by * n + 20;
        m.height[notch] = m.height[mouth] = m.height[fjord] = -150;
        m.height[dip] = -24;
        m.river[mouth + n] = 1;
        for (int j = coast; j < coast + 12; j++) m.height[j * n + 100] = -40;
        float[] old = m.height.clone();
        Shelf.apply(m, new WorldNoise(42, s), new RockField(new WorldNoise(42, s)));
        assertTrue(m.height[notch] > -20, "still a notch: " + m.height[notch]);
        assertEquals(-150, m.height[mouth], "a river's mouth stays");
        assertEquals(-150, m.height[fjord], "a fjord's mouth stays");
        assertEquals(-24, m.height[dip], "a small dip stays");
        assertArrayEquals(old, m.bare, "the floor the shoreline is drawn from stays");
        for (int c = 0; c < n * n; c++) if (old[c] > 0) assertEquals(old[c], m.height[c], "land stays");
    }

    private static RegionMaps base(WorldNoise wn, GenSettings s, int rx) {
        RegionMaps m = new RegionMaps(rx, 0, s.cellsPerRegion(), s.marginCells(), s.cellSize());
        Terrain.base(m, s, wn);
        System.arraycopy(m.height, 0, m.preHeight, 0, m.height.length);
        return m;
    }
}
