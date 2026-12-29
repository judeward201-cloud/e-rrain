package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Ranges at the sea get their foothills first (G1.9.37). */
class ShoreRangeTest {
    static final GenSettings S = GenSettings.DEFAULT;
    static final int STEP = 64, N = 380, SHORE = 640 / STEP;

    static float[] ground(WorldNoise wn, int x0, int z0) {
        float[] h = new float[N * N];
        java.util.stream.IntStream.range(0, N).parallel().forEach(j -> {
            for (int i = 0; i < N; i++) h[j * N + i] = (float) Terrain.ground(wn, S, x0 + i * STEP, z0 + j * STEP, 0);
        });
        return h;
    }

    /** {coast points, of them with 500+ ground within 640 blocks}. */
    static int[] walls(float[] h) {
        int[] c = new int[2];
        for (int j = SHORE; j < N - SHORE; j++) for (int i = SHORE; i < N - SHORE; i++) {
            int k = j * N + i;
            if (h[k] <= 0 || h[k - 1] > 0 && h[k + 1] > 0 && h[k - N] > 0 && h[k + N] > 0) continue;
            c[0]++;
            boolean high = false;
            for (int b = -SHORE; b <= SHORE && !high; b++) for (int a = -SHORE; a <= SHORE; a++)
                if (a * a + b * b <= SHORE * SHORE && h[k + b * N + a] >= 500) { high = true; break; }
            if (high) c[1]++;
        }
        return c;
    }

    @Test
    void fewerWallsAtTheSea() {
        int[] was = new int[2], now = new int[2];
        int seaMoved = 0, inland = 0, raised = 0;
        for (long seed : new long[]{42, 777}) {
            WorldNoise wn = new WorldNoise(seed, S);
            float[] b = ground(wn, -N / 2 * STEP, -N / 2 * STEP), a;
            double keep = Terrain.SHORE_WALLS;
            Terrain.SHORE_WALLS = -9; // the old shape: nothing held back
            try { a = ground(wn, -N / 2 * STEP, -N / 2 * STEP); } finally { Terrain.SHORE_WALLS = keep; }
            int[] p = walls(a), q = walls(b);
            for (int t = 0; t < 2; t++) { was[t] += p[t]; now[t] += q[t]; }
            for (int k = 0; k < a.length; k++) {
                if (a[k] > 0 != b[k] > 0) seaMoved++;
                if (b[k] > a[k] + 0.01) raised++;
                if (a[k] >= 700 && b[k] == a[k]) inland++;
            }
        }
        String all = "coast with a wall " + was[1] + "/" + was[0] + " -> " + now[1] + "/" + now[0] + ", sea moved " + seaMoved + ", 700+ unchanged " + inland;
        System.out.println(all);
        // Over 49 km squares of four seeds (RangeShoreScan ground) 0.36, 0.43, 0.59 and 0.41 of it are left; here 0.53.
        assertTrue(now[1] < 0.65 * was[1], all);
        assertTrue(now[1] > 0, "some walls stay: " + all);
        assertEquals(0, raised, "the ground is only held back, never raised");
        assertTrue(seaMoved <= 0.002 * was[0], all);
        assertTrue(inland > 0, all);
    }
}
