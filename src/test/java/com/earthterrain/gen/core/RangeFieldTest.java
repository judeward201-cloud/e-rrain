package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import org.junit.jupiter.api.Test;

/** G1.9.1: mountain ranges are long belts with a much wider foothill band. */
class RangeFieldTest {
    static final int N = 240;
    static final double STEP = 250.0 / 8192; // 250 blocks per sample, 60 km square

    @Test
    void rangesAreLongAndFoothillsWide() {
        for (long seed : new long[] {8675309L, 42L, 1L}) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            boolean[] core = new boolean[N * N];
            int coreN = 0, footN = 0;
            for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) {
                RangeField.Belt b = RangeField.at(wn, (i - N / 2) * STEP, (j - N / 2) * STEP);
                if (b.core() > 0.5) { core[j * N + i] = true; coreN++; }
                if (b.foothill() > 0.2) footN++;
            }
            assertTrue(coreN > 0, "seed " + seed + ": no range core in 60 km");
            assertTrue(footN > 3 * coreN, "seed " + seed + ": foothill band not much wider than the core: " + footN + " vs " + coreN);
            double[] best = largestComponentAxes(core);
            // Largest range spans at least 25 km and is a belt: mean width (area / span) under a fifth of its span.
            assertTrue(best[0] * 250 > 25_000, "seed " + seed + ": longest range only " + best[0] * 250 + " blocks");
            assertTrue(best[1] < best[0] / 5, "seed " + seed + ": range is a blob: span " + best[0] + ", mean width " + best[1]);
        }
    }

    @Test
    void mountainTermIsDeterministicAndRisesTowardCore() {
        WorldNoise wn = new WorldNoise(5L, GenSettings.DEFAULT);
        assertEquals(Terrain.heightAt(wn, GenSettings.DEFAULT, 1234, -5678, 0), Terrain.heightAt(new WorldNoise(5L, GenSettings.DEFAULT), GenSettings.DEFAULT, 1234, -5678, 0));
        // Foothills: the mountain term is mostly non-zero across the whole foothill band, not only in the core.
        int band = 0, raised = 0;
        for (int j = 0; j < 120; j++) for (int i = 0; i < 120; i++) {
            double bx = (i - 60) * 400.0, bz = (j - 60) * 400.0;
            double u = bx / 8192, v = bz / 8192;
            RangeField.Belt b = RangeField.at(wn, u, v);
            if (b.foothill() > 0.4 && b.core() < 0.05) {
                band++;
                if (Terrain.rawMountain(wn, GenSettings.DEFAULT, bx, bz) > 0.02) raised++;
            }
        }
        assertTrue(band == 0 || raised > band / 3, "foothills not raised: " + raised + " of " + band);
    }

    /** Span and mean width (area / span, in samples) of the largest 8-connected component, from its principal axes. */
    static double[] largestComponentAxes(boolean[] m) {
        boolean[] seen = new boolean[m.length];
        double[] best = {0, 0};
        int bestN = 0;
        for (int s = 0; s < m.length; s++) {
            if (!m[s] || seen[s]) continue;
            ArrayDeque<Integer> q = new ArrayDeque<>();
            q.add(s); seen[s] = true;
            double sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0; int n = 0;
            while (!q.isEmpty()) {
                int c = q.poll(), x = c % N, y = c / N;
                n++; sx += x; sy += y; sxx += x * x; syy += y * y; sxy += x * y;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy;
                    if (nx < 0 || ny < 0 || nx >= N || ny >= N) continue;
                    int k = ny * N + nx;
                    if (m[k] && !seen[k]) { seen[k] = true; q.add(k); }
                }
            }
            if (n <= bestN) continue;
            bestN = n;
            double mx = sx / n, my = sy / n, cxx = sxx / n - mx * mx, cyy = syy / n - my * my, cxy = sxy / n - mx * my;
            double tr = cxx + cyy, det = cxx * cyy - cxy * cxy, d = Math.sqrt(Math.max(0, tr * tr / 4 - det));
            // A uniform strip of length L has variance L^2/12: length = sqrt(12 * lambda).
            double span = Math.sqrt(12 * (tr / 2 + d));
            best = new double[] {span, n / span};
        }
        return best;
    }
}
