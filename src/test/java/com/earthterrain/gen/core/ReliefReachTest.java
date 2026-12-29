package com.earthterrain.gen.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * G1.9.20: no land should lie far from high ground. Seed -6733676438108740264 had a plate interior bounded only by
 * rift and slide borders, so for 20 km nothing rose above rolling steppe. Before the fix 4-15% of land lay more
 * than 12 km from such ground (up to 28 km); after, 0.2-1.6% (up to 18 km). Measures, over a 98 km square, how far each
 * land point lies from ground of at least {@link #HIGH} blocks (before erosion).
 */
class ReliefReachTest {
    static final double HIGH = 500;
    static final int N = 128, STEP = 768;

    /** Distance (km) from each land cell to the nearest high cell; -1 for sea. */
    static double[] reach(long seed) {
        WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
        double[] h = new double[N * N];
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++)
            h[j * N + i] = Terrain.heightAt(wn, GenSettings.DEFAULT, (i - N / 2) * (double) STEP, (j - N / 2) * (double) STEP, 0);
        int[] d = new int[N * N];
        java.util.Arrays.fill(d, Integer.MAX_VALUE);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int k = 0; k < N * N; k++) if (h[k] >= HIGH) { d[k] = 0; q.add(k); }
        while (!q.isEmpty()) {
            int k = q.poll(), i = k % N, j = k / N;
            for (int dj = -1; dj <= 1; dj++) for (int di = -1; di <= 1; di++) {
                int a = i + di, b = j + dj;
                if (a < 0 || b < 0 || a >= N || b >= N) continue;
                int n = b * N + a;
                if (d[n] > d[k] + 1) { d[n] = d[k] + 1; q.add(n); }
            }
        }
        double[] r = new double[N * N];
        for (int k = 0; k < N * N; k++) r[k] = h[k] <= 0 ? -1 : d[k] == Integer.MAX_VALUE ? 999 : d[k] * STEP / 1000.0;
        return r;
    }

    /** Cells this close to the square's edge are not judged: their high ground may lie outside it. */
    static final int MARGIN = 21; // about 16 km

    @Test
    void landStaysNearHighGround() {
        for (long seed : new long[]{-6733676438108740264L, 42L, 8675309L, 7L}) {
            double[] r = reach(seed);
            int land = 0, far = 0;
            double max = 0;
            for (int j = MARGIN; j < N - MARGIN; j++) for (int i = MARGIN; i < N - MARGIN; i++) {
                double x = r[j * N + i];
                if (x < 0) continue;
                land++;
                if (x > 12) far++;
                max = Math.max(max, x);
            }
            System.out.printf("seed %d: farther than 12 km %.1f%% of land, max %.1f km%n", seed, 100.0 * far / land, max);
            assertTrue(max <= 19, "seed " + seed + ": land " + max + " km from high ground");
            assertTrue(far <= 0.02 * land, "seed " + seed + ": " + far + " of " + land + " land cells farther than 12 km");
        }
    }
}
