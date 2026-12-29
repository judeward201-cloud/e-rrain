package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.9.3: rolling hills of 20-120 blocks between plains and mountains, not only next to ranges. */
class RollingHillsTest {
    static final int N = 200, W = 16; // 200 x 200 samples at 125 blocks (25 km); relief in 2 km windows

    @Test
    void hillCountryBetweenPlainsAndMountains() {
        for (long seed : new long[] {8675309L, 42L, 1L}) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            int land = 0, flat = 0, rolling = 0, rollingAway = 0;
            double maxHill = 0;
            for (int oy = -2; oy <= 2; oy++) for (int ox = -2; ox <= 2; ox++) {
                if ((ox + oy) % 2 != 0) continue; // every other square is enough (G5.4.26)
                double cx = ox * 40000, cz = oy * 40000;
                for (int wj = 0; wj < N / W; wj++) for (int wi = 0; wi < N / W; wi++) {
                    double lo = 1e9, hi = -1e9; boolean dry = true, nearRange = false; double hc = 0;
                    for (int j = 0; j < W; j++) for (int i = 0; i < W; i++) {
                        double bx = cx + (wi * W + i) * 125.0, bz = cz + (wj * W + j) * 125.0;
                        double h = Terrain.heightAt(wn, GenSettings.DEFAULT, bx, bz, 0);
                        if (h < 1) dry = false;
                        h -= Terrain.plateauAt(wn, bx, bz); // steps between ground levels (G1.9.4) are not hills
                        lo = Math.min(lo, h); hi = Math.max(hi, h);
                        if (RangeField.at(wn, bx / 8192, bz / 8192).foothill() > 0.15) nearRange = true;
                        if (i == W / 2 && j == W / 2) { hc = Terrain.hillsAt(wn, bx, bz); maxHill = Math.max(maxHill, hc); }
                    }
                    if (!dry) continue;
                    land++;
                    double r = hi - lo;
                    if (hc < 10) flat++; // no hill country here: plains (or ranges) keep their own relief
                    if (r >= 20 && r <= 160) { rolling++; if (!nearRange) rollingAway++; }
                }
            }
            String m = "seed " + seed + ": land " + land + " flat " + flat + " rolling " + rolling + " away " + rollingAway;
            assertTrue(land > 100, m);
            assertTrue(rolling > land / 5, "too little rolling relief: " + m);
            assertTrue(flat > land / 5, "hills everywhere, no plains left: " + m);
            assertTrue(rollingAway > 0, "hills only next to ranges: " + m);
            assertTrue(maxHill > 60 && maxHill <= Terrain.HILL_MAX + 1e-9, "hill height " + maxHill);
        }
    }
}
