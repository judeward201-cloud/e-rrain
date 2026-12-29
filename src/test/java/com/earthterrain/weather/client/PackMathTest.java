package com.earthterrain.weather.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PackMathTest {
    @Test
    void theSkyIsNotGreyedTwice() {
        assertEquals(0, PackMath.missing(0, 0));
        assertEquals(0, PackMath.missing(0.97f, 1), 1e-6);
        assertTrue(PackMath.missing(0.95f, 0.19f) > 0.99f, "dry overcast: all of it is ours, sun and all");
        float last = 2;
        for (float rain = 0; rain <= 1; rain += 0.05f) {
            float m = PackMath.missing(0.9f, rain);
            assertTrue(m <= last && m >= 0);
            last = m;
        }
    }

    @Test
    void smokeLosesItsSunUnderCloud() {
        float[] clear = PackMath.smoke(0.8f, 0, 0), grey = PackMath.smoke(0.8f, 1, 0.5f);
        assertTrue(grey[0] < 0.3f * clear[0]);
        assertEquals(clear[1], grey[1]);
        assertEquals(0.5f, grey[2]);
        for (float v : PackMath.smoke(5, 0, 5)) assertTrue(v <= 1);
    }
}
