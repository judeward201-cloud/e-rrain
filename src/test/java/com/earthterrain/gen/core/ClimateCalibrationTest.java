package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Land rain and temperature stay near the spec's calibrated quantiles (spec stage 3: q10 0.15, median 0.37, q90 0.62, q98 0.86). */
class ClimateCalibrationTest {
    @Test
    void calibrationKeepsTheOrder() {
        double last = 0;
        for (double r = 0.1; r < 3; r += 0.01) {
            double v = ClimateModel.calibrate(r);
            assertTrue(v > last, "rising at " + r);
            assertTrue(v < 1.2, "below the clamp at " + r);
            last = v;
        }
    }

    @Test
    @Tag("slow")
    void landQuantilesNearTheTargets() {
        GenSettings s = GenSettings.DEFAULT;
        float[] rain = new float[0], temp = new float[0];
        for (long seed : new long[] {42L, 8675309L, 12345L, 7L, 20261210L, -555L}) {
            RegionMaps m = RegionPipeline.generate(new WorldNoise(seed, s), s, 0, 0);
            int k = rain.length;
            rain = Arrays.copyOf(rain, k + m.height.length);
            temp = Arrays.copyOf(temp, rain.length);
            for (int c = 0; c < m.height.length; c++) {
                if (m.height[c] <= 0) continue;
                rain[k] = m.rain[c];
                temp[k++] = m.temp[c] * 50 - 15; // stored 0..1, checked in C
            }
            rain = Arrays.copyOf(rain, k);
            temp = Arrays.copyOf(temp, k);
        }
        Arrays.sort(rain);
        Arrays.sort(temp);
        String all = String.format("rain q10 %.2f q50 %.2f q90 %.2f q98 %.2f, temp C q02 %.1f q50 %.1f q98 %.1f",
                q(rain, .1), q(rain, .5), q(rain, .9), q(rain, .98), q(temp, .02), q(temp, .5), q(temp, .98));
        System.out.println(all);
        assertEquals(0.15, q(rain, .1), 0.05, all);
        assertEquals(0.37, q(rain, .5), 0.05, all);
        assertEquals(0.62, q(rain, .9), 0.06, all);
        assertEquals(0.86, q(rain, .98), 0.08, all);
        assertEquals(-16, q(temp, .02), 6, all);
        assertEquals(6, q(temp, .5), 5, all);
        assertEquals(28, q(temp, .98), 5, all);
    }

    private static double q(float[] v, double p) {
        return v[(int) (p * (v.length - 1))];
    }
}
