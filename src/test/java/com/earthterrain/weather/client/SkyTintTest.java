package com.earthterrain.weather.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkyTintTest {
    static final float[] DAY = {0.516f, 0.622f, 0.805f};

    @Test void clearSkyStaysClear() {
        assertEquals(0, SkyTint.overcast(0.2f, 0), 1e-6);
        assertEquals(0, SkyTint.storm(2, 0.9f), 1e-6);
    }

    @Test void overcastGreysAndStormDarkens() {
        assertTrue(SkyTint.overcast(1, 0) > 0.85f);
        float[] g = SkyTint.grey(DAY, 0), s = SkyTint.grey(DAY, 1);
        assertTrue(Math.abs(g[0] - g[2]) < 0.06f, "grey, not blue");
        assertTrue(s[1] < g[1] * 0.5f, "storm is darker");
        assertTrue(SkyTint.storm(12, 0.8f) > 0.99f);
    }

    @Test void changesAreSmooth() {
        float last = 0;
        for (int i = 0; i <= 100; i++) {
            float o = SkyTint.overcast(i / 100f, 0);
            assertTrue(o - last < 0.03f && o >= last);
            last = o;
        }
    }
}
