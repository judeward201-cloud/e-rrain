package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** {@link Terrain#seaDistance} leaves ring points early; the ranges must come out as if it never did (G5.2.11). */
class SeaDistanceTest {
    static final GenSettings S = GenSettings.DEFAULT;

    /** The same estimate with every point of the ring worked out in full. */
    static double full(WorldNoise wn, double u, double v, double c) {
        if (c <= 0) return 0;
        double low = c, r = Terrain.SHORE_RING / 8192, q = Math.sqrt(0.5);
        double[] cos = {1, q, 0, -q, -1, -q, 0, q};
        for (int k = 0; k < 8; k++) {
            double a = u + r * cos[k], e = v + r * cos[(k + 6) % 8];
            low = Math.min(low, Terrain.continent(wn, S, a, e, a + 0.22 * wn.warpA.fbm(a * 2, e * 2, 3), e + 0.22 * wn.warpB.fbm(a * 2 + 5.2, e * 2 + 1.3, 3)));
        }
        return low >= c ? 1e9 : Terrain.SHORE_RING * c / (c - low);
    }

    @Test
    void earlyExitChangesNothing() {
        double last = Math.max(Terrain.SHORE_FOOT, Terrain.SHORE_PEAK);
        int near = 0, far = 0;
        for (long seed : new long[]{42, 777, 8675309}) {
            WorldNoise wn = new WorldNoise(seed, S);
            for (int j = -100; j < 100; j++) for (int i = -100; i < 100; i++) {
                double u = i * 330 / 8192.0, v = j * 330 / 8192.0;
                double c = Terrain.continent(wn, S, u, v, u + 0.22 * wn.warpA.fbm(u * 2, v * 2, 3), v + 0.22 * wn.warpB.fbm(u * 2 + 5.2, v * 2 + 1.3, 3));
                if (c <= 0 || c >= Terrain.SHORE_INLAND) continue;
                double want = full(wn, u, v, c), got = Terrain.seaDistance(wn, S, u, v, c);
                if (want < last) { near++; assertEquals(want, got, 0, seed + " " + i + "," + j); }
                else { far++; assertTrue(got >= last, seed + " " + i + "," + j + ": " + got + " for " + want); }
            }
        }
        assertTrue(near > 1000 && far > 1000, near + " near, " + far + " far");
    }

    @Test
    void noiseStaysUnderTheBound() {
        double most = 0;
        for (int seed = 0; seed < 4; seed++) {
            Simplex n = new Simplex(seed);
            for (int j = 0; j < 1500; j++) for (int i = 0; i < 1500; i++) most = Math.max(most, Math.abs(n.noise(i * 0.0371, j * 0.0413)));
        }
        assertTrue(most < Simplex.MOST, "largest " + most);
        assertTrue(most > 0.8, "largest " + most);
    }
}
