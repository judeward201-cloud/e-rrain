package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.9.4: lowlands stand at several levels: flat ground with steps (escarpments) between, some of them ramps. */
class PlateauTest {
    static final long[] SEEDS = {8675309L, 42L, 1L};

    @Test
    void lowlandsStandAtSeveralLevelsWithSteps() {
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            int land = 0, flat = 0, steep = 0, ramp = 0, wall = 0, tops = 0, flatTops = 0;
            int[] level = new int[4];
            double max = 0, maxSlope = 0;
            for (int j = -160; j < 160; j++) for (int i = -160; i < 160; i++) {
                double bx = i * 400.0, bz = j * 400.0;
                if (Terrain.heightAt(wn, GenSettings.DEFAULT, bx, bz, 0) < 1) continue;
                if (RangeField.at(wn, bx / 8192, bz / 8192).foothill() > 0.3) continue;
                land++;
                double p = Terrain.plateauAt(wn, bx, bz);
                double slope = Math.hypot(Terrain.plateauAt(wn, bx + 32, bz) - p, Terrain.plateauAt(wn, bx, bz + 32) - p) / 32;
                max = Math.max(max, p);
                maxSlope = Math.max(maxSlope, slope);
                if (slope > 1.6) wall++;
                if (p > 1 && slope < 0.03) { // the finished ground on a raised level, hills and detail included
                    tops++;
                    double h = Terrain.heightAt(wn, GenSettings.DEFAULT, bx, bz, 0);
                    double hx = Terrain.heightAt(wn, GenSettings.DEFAULT, bx + 64, bz, 0) - h, hz = Terrain.heightAt(wn, GenSettings.DEFAULT, bx, bz + 64, 0) - h;
                    if (Math.hypot(hx, hz) / 64 < 0.12) flatTops++;
                }
                if (slope < 0.03) {
                    flat++;
                    level[p < 1 ? 0 : p <= 87 ? 1 : p <= 150 ? 2 : 3]++;
                } else if (slope > 0.3) steep++;
                else ramp++;
            }
            String m = "seed " + seed + ": land " + land + " flat " + flat + " steep " + steep + " ramp " + ramp
                    + " levels " + java.util.Arrays.toString(level) + " max " + max + " maxSlope " + maxSlope + " wall " + wall + " tops " + tops + " flat tops " + flatTops;
            System.out.println(m);
            assertTrue(land > 2000, m);
            assertTrue(flat > 0.7 * land, "levels are not flat: " + m);
            int raised = level[1] + level[2] + level[3];
            assertTrue(level[0] > raised, "hardly any plain left: " + m);
            assertTrue(raised > 0.1 * land, "hardly any raised ground: " + m);
            for (int k = 1; k < 4; k++) assertTrue(level[k] > 0.15 * raised, "level " + k + " missing: " + m);
            assertTrue(steep > 0.01 * land, "no escarpments: " + m);
            assertTrue(ramp > 0.01 * land, "no ramps up: " + m);
            assertTrue(max <= 3 * Terrain.STEP_MAX + 1e-9, m);
            assertTrue(flatTops > 0.5 * tops, "raised levels are not tableland: " + m);
            assertTrue(maxSlope < 2.5 && wall < 0.005 * land, "step is a wall: " + m);
        }
    }

    @Test
    void coastStaysLowAndNothingSinks() {
        for (long seed : SEEDS) {
            WorldNoise wn = new WorldNoise(seed, GenSettings.DEFAULT);
            int shore = 0;
            for (int j = -120; j < 120; j++) for (int i = -120; i < 120; i++) {
                double bx = i * 400.0, bz = j * 400.0;
                double p = Terrain.plateauAt(wn, bx, bz);
                assertTrue(p >= 0, "plateau term lowers the ground at " + bx + "," + bz);
                double h = Terrain.heightAt(wn, GenSettings.DEFAULT, bx, bz, 0);
                if (h <= 0) assertTrue(p < 1, "raised ground under the sea at " + bx + "," + bz);
                if (h > 0 && Terrain.heightAt(wn, GenSettings.DEFAULT, bx + 100, bz, 0) <= 0) {
                    shore++;
                    assertEquals(0, p, 1e-9, "plateau on the beach at " + bx + "," + bz);
                }
            }
            assertTrue(shore > 20, "seed " + seed + ": only " + shore + " shore points");
        }
    }
}
