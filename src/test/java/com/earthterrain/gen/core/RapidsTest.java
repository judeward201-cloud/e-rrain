package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Flat reaches of the plan rivers ({@link ContinentalPlan#reach}, G1.9.15.2.2). */
class RapidsTest {
    @Test
    void reachesAreNeverHigherAndNeverRiseDownstream() {
        int was = ContinentalPlan.RAPID;
        try {
            ContinentalPlan.RAPID = 0;
            assertEquals(12.3, ContinentalPlan.reach(12.3));
            ContinentalPlan.RAPID = 3;
            double before = Double.POSITIVE_INFINITY;
            for (double l = 40; l >= 0; l -= 0.01) {
                double r = ContinentalPlan.reach(l);
                assertTrue(r <= l && r > l - 3 - 1e-9 && r >= 0, l + " -> " + r);
                assertTrue(r <= before, "rises at " + l);
                before = r;
            }
        } finally {
            ContinentalPlan.RAPID = was;
        }
    }
}
