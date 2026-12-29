package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.Instruments.Kind;
import com.earthterrain.weather.core.Instruments.Reading;
import org.junit.jupiter.api.Test;

/** Checker tests for the weather instruments. */
class InstrumentsCheckTest {
    static Reading r(float tempC, float p, float trend, float u, float v, float precip, byte type, float instab) {
        return new Reading(tempC, p, trend, u, v, precip, type, 0.5f, instab, 0, 0, 0);
    }

    @Test
    void everySignalIsInRangeForExtremeReadings() {
        float[] big = {-1e6f, -50, 0, 50, 1e6f, Float.NaN};
        for (float x : big) {
            Reading rd = new Reading(x, x, x, x, x, Math.abs(x), AtmosphereGrid.HAIL, x, x, x, x, 0);
            for (Kind k : Kind.values()) {
                int s = Instruments.signal(k, rd);
                assertTrue(s >= 0 && s <= 15, k + " " + x + " -> " + s);
            }
        }
    }

    @Test
    void scalesAreMonotonic() {
        int last = -1;
        for (int hpa = 950; hpa <= 1060; hpa++) {
            int s = Instruments.barometer(r(15, hpa, 0, 0, 0, 0, AtmosphereGrid.NONE, 0));
            assertTrue(s >= last);
            last = s;
        }
        assertEquals(0, Instruments.barometer(r(15, 970, 0, 0, 0, 0, AtmosphereGrid.NONE, 0)));
        assertEquals(15, Instruments.barometer(r(15, 1040, 0, 0, 0, 0, AtmosphereGrid.NONE, 0)));
        assertEquals(0, Instruments.thermometer(r(-20, 1013, 0, 0, 0, 0, AtmosphereGrid.NONE, 0)));
        assertEquals(15, Instruments.thermometer(r(40, 1013, 0, 0, 0, 0, AtmosphereGrid.NONE, 0)));
        // 2 m/s per level
        assertEquals(5, Instruments.anemometer(r(15, 1013, 0, 1, 0, 0, AtmosphereGrid.NONE, 0)));
        assertEquals(15, Instruments.rainGauge(r(15, 1013, 0, 0, 0, 1.5f, AtmosphereGrid.RAIN, 0)));
    }

    @Test
    void windFromAllQuadrants() {
        assertEquals(0, r(0, 1013, 0, 0, 1, 0, AtmosphereGrid.NONE, 0).windFromDeg(), 1e-6);   // toward +Z (south) = from north
        assertEquals(180, r(0, 1013, 0, 0, -1, 0, AtmosphereGrid.NONE, 0).windFromDeg(), 1e-6);
        assertEquals(90, r(0, 1013, 0, -1, 0, 0, AtmosphereGrid.NONE, 0).windFromDeg(), 1e-6);
    }

    @Test
    void sirenIsQuietForLightRainAndModerateWind() {
        assertEquals(0, Instruments.siren(r(12, 1008, -0.5f, 0.8f, 0, 0.4f, AtmosphereGrid.RAIN, 2)));
        assertEquals(15, Instruments.siren(r(-5, 990, 0, 2.5f, 0, 0.1f, AtmosphereGrid.NONE, 0))); // 25 m/s gale
    }

    @Test
    void describeHasNoCarriageReturn() {
        // Minecraft chat shows '\r' (from %n on Windows) as a glyph; use '\n' only.
        for (Kind k : Kind.values()) {
            String s = Instruments.describe(k, InstrumentsTest.calm());
            assertTrue(s.indexOf('\r') < 0, k + " has \r");
        }
    }

    @Test
    void cellsThatScrollInHaveNoStaleTrend() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 1, 24);
        g.step(24.01);
        // Deep low everywhere, captured into the 3-hour snapshot.
        g.lows.add(new AtmosphereGrid.Low(0, 0, 40, 1_000_000, false));
        g.step(24.13);
        g.step(24.2);
        g.lows.clear();
        int n = WeatherSettings.DEFAULT.cells();
        g.shift(n / 2, n / 2); // three quarters of the grid scrolls in fresh
        int fresh = n * n - 1; // the last cell is certainly new
        assertEquals(0, g.pTrend[fresh], 1e-6, "fresh cell carries a stale trend");
        g.step(24.38); // next 3-hour boundary: the fresh cell only takes its first snapshot
        assertEquals(0, g.pTrend[fresh], 1e-6, "trend before a full 3-hour window");
        g.step(24.51); // one more: a real 3-hour change, small with no lows around
        assertTrue(Math.abs(g.pTrend[fresh]) < 10, "trend in a fresh cell " + g.pTrend[fresh]);
    }
}
