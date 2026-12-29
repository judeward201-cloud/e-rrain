package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** G2.1.25: the nearest rain in /tc weather, and the centre and scale of the weather map. */
class NearestRainTest {
    /** A grid with no rain; the point tested is the centre of cell (16, 16), block (128, 128). */
    private static AtmosphereGrid dry() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 1, 24);
        Arrays.fill(g.precip, 0);
        Arrays.fill(g.ptype, AtmosphereGrid.NONE);
        return g;
    }

    private static void rain(AtmosphereGrid g, int i, int j, byte type) {
        g.precip[j * g.n + i] = 0.5f;
        g.ptype[j * g.n + i] = type;
    }

    @Test
    void dryEverywhereGivesNull() {
        AtmosphereGrid g = dry();
        assertNull(NearestRain.find(g, 128, 128));
        Arrays.fill(g.precip, 0.01f); // a trace is not rain
        assertNull(NearestRain.find(g, 128, 128));
    }

    @Test
    void rainOnThePointIsHere() {
        AtmosphereGrid g = dry();
        rain(g, 16, 16, AtmosphereGrid.SNOW);
        NearestRain r = NearestRain.find(g, 128, 128);
        assertTrue(r.here());
        assertEquals(0, r.distance());
        assertEquals(AtmosphereGrid.SNOW, r.type());
        assertEquals(0.5, r.precip(), 1e-6);
    }

    @Test
    void nearestOfSeveralWithDistanceAndBearing() {
        AtmosphereGrid g = dry();
        rain(g, 20, 16, AtmosphereGrid.RAIN); // 4 cells east
        rain(g, 16, 2, AtmosphereGrid.HAIL);  // 14 cells north
        NearestRain r = NearestRain.find(g, 128, 128);
        assertFalse(r.here());
        assertEquals(4 * 256, r.distance(), 1e-6);
        assertEquals(90, r.bearingDeg(), 1e-6);
        assertEquals(AtmosphereGrid.RAIN, r.type());

        rain(g, 16, 13, AtmosphereGrid.HAIL); // 3 cells north
        r = NearestRain.find(g, 128, 128);
        assertEquals(3 * 256, r.distance(), 1e-6);
        assertEquals(0, r.bearingDeg(), 1e-6);
        assertEquals(AtmosphereGrid.HAIL, r.type());
    }

    @Test
    void worksFromOutsideTheGrid() {
        AtmosphereGrid g = dry();
        rain(g, 0, 16, AtmosphereGrid.RAIN); // cell centre at x -3968
        NearestRain r = NearestRain.find(g, -10000, 128);
        assertFalse(r.here());
        assertEquals(6032, r.distance(), 1e-6);
        assertEquals(90, r.bearingDeg(), 1e-6);
    }

    @Test
    void mapTellsItsCentreAndScale() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 1000, -3000, 1, 24);
        assertEquals("centre 768, -3072; 16 blocks per pixel, 8192 blocks wide; north is up", WeatherMapExport.describe(g));
        assertEquals(8192 / 16, WeatherMapExport.render(g, "precip").getWidth());
    }
}
