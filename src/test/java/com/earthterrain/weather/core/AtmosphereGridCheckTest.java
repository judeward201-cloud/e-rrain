package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Checker's extra cases: steady lift, edges, time jumps, recentring far away. */
class AtmosphereGridCheckTest {
    /** Warm humid land rising steadily to the east (slope 0.3), strong wind blowing up the slope everywhere. */
    static final ClimateSource RAMP = (x, z, o) -> {
        o.water = false;
        o.height = 100 + 0.3f * (x + 5000);
        o.tempC = 28;
        o.rain = 1.0f;
        o.sun = 0.6f;
        o.windU = 1.2f;
        o.windV = 0;
        o.forest = 0;
    };

    private static void stepFor(AtmosphereGrid g, double days) {
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0, steps = (int) Math.round(days / step); i < steps; i++) g.step(g.day + step);
    }

    @Test
    void cloudWaterStaysBoundedUnderSteadyLift() {
        AtmosphereGrid g = new AtmosphereGrid(RAMP, WeatherSettings.DEFAULT, 0, 0, 5, 24);
        stepFor(g, 4);
        float max = 0;
        for (float c : g.cloud) max = Math.max(max, c);
        // Real cloud water is a few g/kg; it must not pile up while rain-out is capped.
        assertTrue(max < 6, "cloud water " + max + " g/kg");
    }

    @Test
    void precipitationOnlyWithCloudWater() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 11, 30);
        stepFor(g, 2);
        for (int k = 0; k < g.n * g.n; k++) {
            if (g.precip[k] > 0.02) {
                assertTrue(g.cloud[k] > 0.2, "precip " + g.precip[k] + " with cloud " + g.cloud[k]);
                assertTrue(g.ptype[k] != AtmosphereGrid.NONE);
            } else {
                assertEquals(AtmosphereGrid.NONE, g.ptype[k]);
            }
            assertTrue(g.precip[k] >= 0 && g.precip[k] <= 2);
            assertTrue(g.cover[k] >= 0 && g.cover[k] <= 1);
            assertTrue(g.fog[k] >= 0 && g.fog[k] <= 1);
        }
    }

    @Test
    void timeGoingBackwardsDoesNothing() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 2, 24);
        stepFor(g, 0.2);
        float[] t = g.t.clone();
        g.step(g.day - 3);
        assertArrayEquals(t, g.t);
        g.step(g.day); // zero step
        assertArrayEquals(t, g.t);
    }

    @Test
    void bigSeasonJumpStaysFinite() {
        AtmosphereGrid g = new AtmosphereGrid(RAMP, WeatherSettings.DEFAULT, 0, 0, 2, 0);
        g.step(72); // /tc season set 72 from day 0
        for (int k = 0; k < g.n * g.n; k++) {
            assertTrue(Float.isFinite(g.t[k]) && Float.isFinite(g.q[k]) && Float.isFinite(g.cloud[k]) && Float.isFinite(g.p[k]));
            assertTrue(g.cloud[k] < 6, "cloud " + g.cloud[k]);
        }
    }

    @Test
    void cellAtEdgesAndNegativeCoordinates() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, -1, -1, 1, 24);
        int span = g.n * g.cs;
        assertEquals(0, g.cellAt(g.originX, g.originZ));
        assertEquals(-1, g.cellAt(g.originX - 0.01, g.originZ));
        assertEquals(-1, g.cellAt(g.originX + span, g.originZ));
        assertEquals(g.n * g.n - 1, g.cellAt(g.originX + span - 0.01, g.originZ + span - 0.01));
        assertTrue(g.cellAt(-1, -1) >= 0);
        assertTrue(Float.isFinite(g.sampleAt(g.t, g.originX - 10_000, g.originZ + 10_000)), "sampling outside clamps");
    }

    @Test
    void recentreFarAwayReloadsClimateEverywhere() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 1, 24);
        stepFor(g, 0.3);
        g.recentre(-50_000, 70_000); // whole grid scrolls out: all sea at x < 0
        int k = g.cellAt(-50_000, 70_000);
        assertTrue(k >= 0);
        for (int c = 0; c < g.n * g.n; c++) assertTrue(g.isWater(c), "cell " + c + " should be sea");
        stepFor(g, 0.2);
        for (float t : g.t) assertTrue(Float.isFinite(t));
    }

    @Test
    void sameSeedDifferentStartPositionsAreIndependent() {
        AtmosphereGrid a = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 9, 24);
        AtmosphereGrid b = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 9, 24);
        stepFor(a, 0.5);
        stepFor(b, 0.25);
        stepFor(b, 0.25);
        assertArrayEquals(a.cloud, b.cloud, "stepping in pieces is the same as stepping at once");
    }
}
