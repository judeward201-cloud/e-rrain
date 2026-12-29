package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The weather-station radar picture. */
class RadarTest {
    private static WeatherWorld world() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 1, 24);
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0; i < 30; i++) w.step(w.active.day + step);
        return w;
    }

    @Test
    void showsLandAndSeaAroundTheStation() {
        WeatherWorld w = world();
        Radar r = Radar.sample(w.active, w.background, 0, 0, Radar.RANGES[0]);
        assertEquals(Radar.SIZE * Radar.SIZE, r.precip.length);
        // COAST: sea west of x = 0, land east.
        assertTrue(r.water[(Radar.SIZE / 2) * Radar.SIZE + 2], "west edge is sea");
        assertFalse(r.water[(Radar.SIZE / 2) * Radar.SIZE + Radar.SIZE - 3], "east edge is land");
    }

    @Test
    void precipitationInTheSimShowsOnTheRadar() {
        WeatherWorld w = world();
        AtmosphereGrid a = w.active;
        // Paint heavy rain into the active grid's centre cells and sample right after.
        int k = a.cellAt(0, 0);
        a.precip[k] = 1.5f; a.ptype[k] = AtmosphereGrid.RAIN;
        Radar r = Radar.sample(a, w.background, 0, 0, Radar.RANGES[0]);
        int centre = (Radar.SIZE / 2) * Radar.SIZE + Radar.SIZE / 2;
        assertTrue((r.precip[centre] & 255) > 60, "radar at the station " + (r.precip[centre] & 255));
        assertEquals(AtmosphereGrid.RAIN, r.ptype[centre]);
    }

    /** The smooth edge of a snowfall reaches into dry cells and must not turn into rain there. */
    @Test
    void theEdgeOfASnowfallStaysSnow() {
        WeatherWorld w = world();
        AtmosphereGrid a = w.active;
        java.util.Arrays.fill(a.precip, 0);
        java.util.Arrays.fill(a.ptype, AtmosphereGrid.NONE);
        int k = a.cellAt(0, 0);
        a.precip[k] = 1.5f; a.ptype[k] = AtmosphereGrid.SNOW;
        Radar r = Radar.sample(a, w.background, 0, 0, Radar.RANGES[0]);
        int echoes = 0;
        for (int p = 0; p < r.precip.length; p++) {
            if (r.precip[p] == 0) continue;
            echoes++;
            assertEquals(AtmosphereGrid.SNOW, r.ptype[p], "pixel " + p);
        }
        assertTrue(echoes > 0);
    }

    @Test
    void wideRangeUsesTheBackgroundBeyondTheActiveGrid() {
        WeatherWorld w = world();
        Radar r = Radar.sample(w.active, w.background, 0, 0, Radar.RANGES[2]);
        // The far corner (16 km out) lies outside the 8 km active grid but inside the background: still land/sea data.
        int corner = Radar.SIZE + 1;
        boolean anyWater = false, anyLand = false;
        for (boolean b : r.water) { anyWater |= b; anyLand |= !b; }
        assertTrue(anyWater && anyLand);
        assertTrue(r.water[corner], "far west is sea");
    }

    @Test
    void lowsAndFrontsInRangeAreListedRelativeToTheStation() {
        WeatherWorld w = world();
        w.background.lows.clear();
        AtmosphereGrid.Low l = new AtmosphereGrid.Low(5000, -2000, 20, 6000, false);
        l.age = 1; l.hu = 2;
        w.background.lows.add(l);
        w.background.lows.add(new AtmosphereGrid.Low(900_000, 0, 20, 6000, false)); // far away: not listed
        Radar r = Radar.sample(w.active, w.background, 1000, 0, Radar.RANGES[2]);
        assertEquals(1, r.lows.size());
        Radar.Front f = r.lows.get(0);
        assertEquals(4000, f.x(), 1e-3);
        assertNotNull(f.cold());
        assertNotNull(f.warm());
        AtmosphereGrid.Low young = new AtmosphereGrid.Low(0, 0, 6, 6000, false);
        w.background.lows.add(young);
        Radar r2 = Radar.sample(w.active, w.background, 0, 0, Radar.RANGES[2]);
        assertNull(r2.lows.get(r2.lows.size() - 1).cold(), "a new low has no fronts yet");
    }

    private static Radar blank() {
        int c = Radar.SIZE * Radar.SIZE;
        return new Radar(0, 0, 3000, new byte[c], new byte[c], new byte[c], new boolean[c], java.util.List.of());
    }

    /** Smoother echoes (G2.4.8): between a dry and a wet pixel the rain runs down in steps, and keeps its kind. */
    @Test
    void echoesFadeBetweenPixels() {
        Radar r = blank();
        int px = 3, row = 20, w = Radar.SIZE * px;
        for (int j = 0; j < Radar.SIZE; j++) for (int i = 0; i < Radar.SIZE; i++) {
            int k = j * Radar.SIZE + i;
            r.precip[k] = (byte) (i < 30 ? 240 : 0);
            r.ptype[k] = i < 30 ? j < 40 ? AtmosphereGrid.RAIN : AtmosphereGrid.SNOW : AtmosphereGrid.NONE;
        }
        int[] p = r.picture(px);
        assertEquals(w * w, p.length);
        java.util.Set<Integer> across = new java.util.LinkedHashSet<>();
        for (int x = 28 * px; x < 32 * px; x++) across.add(p[row * px * w + x]);
        assertTrue(across.size() >= 4, "steps between heavy and dry: " + across.size());
        assertEquals(Radar.colour(240, AtmosphereGrid.RAIN), p[row * px * w + 5 * px + 1]);
        assertEquals(0xFF1F2B20, p[row * px * w + 50 * px + 1], "dry land");
        assertEquals(Radar.colour(80, AtmosphereGrid.SNOW), p[(50 * px + 1) * w + 30 * px], "a third of 240, still snow");
        for (int c : p) assertEquals(0xFF, c >>> 24, "opaque");
    }

    @Test
    void theCoastStaysSharp() {
        Radar r = blank();
        for (int k = 0; k < r.water.length; k++) r.water[k] = k % Radar.SIZE < 10;
        int[] p = r.picture(3);
        assertEquals(0xFF14233A, p[29]);
        assertEquals(0xFF1F2B20, p[31]);
        assertTrue(p[30] != p[29] && p[30] != p[31], "a lighter edge");
        assertEquals(p[30], p[30 + 100 * Radar.SIZE * 3], "all along it");
    }

    @Test
    void theWheelStopsAtBothEnds() {
        assertEquals(0, Radar.zoomed(0, 1));
        assertEquals(1, Radar.zoomed(2, 1));
        assertEquals(2, Radar.zoomed(1, -1));
        assertEquals(2, Radar.zoomed(2, -3));
    }

    @Test
    void radarColoursRunFromNoneToHeavy() {
        assertEquals(0, Radar.colour(0, AtmosphereGrid.RAIN));
        assertTrue(Radar.colour(30, AtmosphereGrid.RAIN) != Radar.colour(250, AtmosphereGrid.RAIN));
        assertTrue(Radar.colour(200, AtmosphereGrid.SNOW) != Radar.colour(200, AtmosphereGrid.RAIN));
        assertEquals(0xFF, Radar.colour(250, AtmosphereGrid.RAIN) >>> 24, "opaque");
    }
}
