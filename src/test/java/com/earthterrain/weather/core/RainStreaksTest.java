package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RainStreaksTest {
    @Test
    void thinAndEvenlySpread() {
        int[] p = RainStreaks.picture();
        int[] seen = new int[4];
        for (int i = 0; i < p.length; i++) if (p[i] >>> 24 > 12) seen[i / (p.length / 4)]++;
        int all = 0;
        for (int s : seen) {
            all += s;
            assertTrue(s > 100, "a gap in the rain");
        }
        double share = all / (double) p.length;
        assertTrue(share > 0.02 && share < 0.15, "share " + share);
    }

    @Test
    void sheetLeansWithItsTopUpwind() {
        float[] c = new float[20];
        RainStreaks.sheet(c, 0, 0, 0.5, 0, 10, -10, new double[] {0.5, 0}, 0, 0, 5);
        assertEquals(-5.5f, c[0], 1e-6);
        assertEquals(4.5f, c[15], 1e-6);
        assertEquals(0, c[4]);
        assertEquals(5, c[19]);
    }

    @Test
    void wallsFacingTheWindGetWetter() {
        assertTrue(RainStreaks.wall(10) > RainStreaks.wall(0));
        assertTrue(RainStreaks.wall(-20) > 0);
        assertEquals(1, RainStreaks.wall(50));
        float[] grey = {0.3f, 0.32f, 0.35f}, drop = RainStreaks.tint(grey, 1);
        assertTrue(drop[1] > grey[1] * 1.5, "seen against a storm");
        assertTrue(drop[1] < RainStreaks.tint(grey, 0)[1]);
        assertTrue(RainStreaks.lit(15) > RainStreaks.lit(0));
    }
}
