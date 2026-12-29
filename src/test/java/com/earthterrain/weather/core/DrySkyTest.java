package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The air keeps its climate's moisture, and time jumps give the same weather as playing through them (G2.1.24). */
class DrySkyTest {
    /** Warm, fairly wet land with cold ridges every 4 km across a steady wind. */
    private static final ClimateSource RIDGES = (x, z, o) -> {
        double h = 600 * (1 + Math.sin(x * 2 * Math.PI / 4096));
        o.tempC = (float) (20 - h * 0.02); o.rain = 0.6f; o.sun = 1; o.height = (float) h;
        o.windU = 0.5f; o.windV = 0.1f; o.water = false; o.forest = 0.3f;
    };

    @Test
    void ridgesDontDryTheAirOut() {
        JumpReport.Row r = JumpReport.run(RIDGES, null, 0, 0, 1, 30, 6, 0.25, 30 / Season.DAY_SECONDS, 1);
        assertTrue(r.humid() > 0.75 && r.humid() < 1.3, "humidity " + r.humid() + " x climate");
        assertTrue(r.rain() > 0.005 && r.rain() < 0.4, "rain " + r.rain());
    }

    @Test
    void aJumpEqualsItsPieces() {
        WeatherWorld a = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 3, 30), b = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 3, 30);
        a.step(31);
        for (int i = 1; i <= 20; i++) b.step(30 + i / 20.0);
        for (int k = 0; k < a.active.t.length; k++) {
            assertEquals(b.active.p[k], a.active.p[k], 0.05, "pressure " + k);
            assertEquals(b.active.q[k], a.active.q[k], 0.05, "humidity " + k);
            assertEquals(b.active.precip[k], a.active.precip[k], 0.05, "rain " + k);
        }
    }
}
