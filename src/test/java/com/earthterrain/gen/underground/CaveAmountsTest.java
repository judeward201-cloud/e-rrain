package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The main cave field's open share of the rock below Y 60 is about the same on every seed (G1.6.1.5: measured
 * 1.13-1.27% on six seeds over 12 km), so no per-seed target is needed; areas differ on purpose (provinces).
 */
@Tag("slow")
class CaveAmountsTest {
    @Test
    void openShareIsSteadyAcrossSeeds() {
        for (long seed : new long[]{42, 8675309, 777, -5}) {
            CaveField f = new CaveField(seed);
            double sum = 0, max = 0;
            int n = 0, empty = 0;
            for (int gx = -4; gx <= 4; gx++) for (int gz = -4; gz <= 4; gz++) {
                CaveField.Mask m = f.fill(gx * 1536, gz * 1536, 64, -508, 60);
                long c = 0;
                for (long b : m.bits) c += Long.bitCount(b);
                double fr = c / (64.0 * 64 * 569);
                sum += fr; n++; max = Math.max(max, fr);
                if (fr < 0.002) empty++;
            }
            double mean = sum / n;
            assertTrue(mean > 0.008 && mean < 0.017, "seed " + seed + " mean " + mean);
            assertTrue(max > 0.03, "seed " + seed + " has no cave province, max " + max);
            assertTrue(empty < n / 2, "seed " + seed + " mostly empty: " + empty + "/" + n);
        }
    }
}
