package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GustsTest {
    @Test
    void averageIsTheSimulatedWind() {
        Gusts g = new Gusts();
        double sum = 0, least = 9, most = 0;
        int n = 0;
        for (int x = -3000; x < 3000; x += 13) for (int z = -3000; z < 3000; z += 13, n++) {
            double v = g.at(x, z, 0, 1);
            sum += v;
            least = Math.min(least, v);
            most = Math.max(most, v);
        }
        assertEquals(1, sum / n, 0.01);
        assertTrue(least > 0.34 && least < 0.6, "lull " + least);
        assertTrue(most < 1.66 && most > 1.4, "gust " + most);
    }

    @Test
    void travelsDownwindWithoutJumps() {
        Gusts g = new Gusts();
        double before = g.at(100, 50, 0, 1), last = before;
        for (int t = 0; t < 40; t++) {
            g.tick(15, -5);
            for (double p = 0; p <= 1; p += 0.25) {
                double now = g.at(100, 50, p, 1);
                assertTrue(Math.abs(now - last) < 0.05);
                last = now;
            }
        }
        assertEquals(before, g.at(130, 40, 1, 1), 1e-9, "the same gust two seconds later");
    }

    @Test
    void bandsAreNarrow() {
        Gusts g = new Gusts();
        int in = 0, n = 0;
        for (int x = 0; x < 400; x++) for (int z = 0; z < 400; z++, n++) if (g.band(x, z) > 0) in++;
        assertTrue(in > n * 0.1 && in < n * 0.45, in / (double) n + " of the ground");
    }

    @Test
    void flakesStayRoundTheEyeAndComeAndGoSoftly() {
        Gusts g = new Gusts();
        float[] c = new float[BlownFlakes.MOST * 20], a = new float[BlownFlakes.MOST];
        int n = BlownFlakes.fill(c, a, 1000, 5000.3, 90, -7000.8, 123456, -9876, 555, 18, 4, g, 0, (x, y, z) -> true);
        assertTrue(n > 700 && n <= 1000);
        for (int i = 0; i < n; i++) {
            double x = c[i * 20], y = c[i * 20 + 1], z = c[i * 20 + 2], far = Math.max(Math.abs(x), Math.abs(z));
            assertTrue(Double.isFinite(x + y + z) && far < BlownFlakes.HALF + 1 && Math.abs(y) < BlownFlakes.HIGH + 1);
            if (far > BlownFlakes.HALF) assertTrue(a[i] < 0.6);
        }
        assertEquals(0, BlownFlakes.fill(c, a, 1000, 0, 90, 0, 0, 0, 0, 18, 4, g, 0, (x, y, z) -> false), "none under a roof");
    }

    @Test
    void streaksLieAlongTheirWay() {
        float[] q = new float[20];
        BlownFlakes.streak(q, 0, 0, 0, 5, 1, 0, 0, 0.02);
        assertEquals(1.04, Math.abs(q[5] - q[0]), 1e-5);
        assertEquals(0.04, Math.abs(q[11] - q[6]), 1e-5);
        BlownFlakes.streak(q, 0, 0, 0, 5, 0, 0, 1, 0.02);
        assertTrue(Math.hypot(q[5] - q[0], q[6] - q[1]) < 0.05, "straight at the eye: a dot");
        BlownFlakes.streak(q, 0, 0, 3, 0, 0, 0, 0, 0.02);
        for (float v : q) assertTrue(Float.isFinite(v));
    }

    @Test
    void sightBreathesWithinLimits() {
        assertEquals(1, BlownFlakes.sight(1));
        assertTrue(BlownFlakes.sight(1.5) < 0.7 && BlownFlakes.sight(2) >= 0.62);
        assertTrue(BlownFlakes.sight(0.5) > 1.8 && BlownFlakes.sight(0) <= 1.9);
        assertEquals(0, BlownFlakes.count(0));
        assertEquals(BlownFlakes.MOST, BlownFlakes.count(1));
    }
}
