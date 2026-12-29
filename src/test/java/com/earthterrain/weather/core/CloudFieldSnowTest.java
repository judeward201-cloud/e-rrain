package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CloudFieldSnowTest {
    /** Usual air, no warm layer above. */
    private static double at(double t) {
        return CloudField.snowShare(t, -30);
    }

    @Test
    void followsTheSimulatedTypes() {
        assertEquals(1, at(-10));
        assertEquals(1, at(0.5));
        assertEquals(0.5, at(1.5), 1e-9, "sleet is half and half");
        assertEquals(0, at(2.5));
        assertEquals(0, at(20));
        assertEquals(0, CloudField.snowShare(-3, -5), "freezing rain is rain");
    }

    @Test
    void hasNoSteps() {
        for (double t = -5; t < 5; t += 0.01) {
            assertTrue(at(t + 0.01) <= at(t));
            assertTrue(Math.abs(CloudField.snowShare(t + 0.01, -13.5) - CloudField.snowShare(t, -13.5)) < 0.02);
        }
    }
}
