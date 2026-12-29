package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Checker's extra cases for the background grid coupling. */
class WeatherWorldCheckTest {
    /** Warm sea west of x = 0, cold land east of it: a sharp climate step inside one background cell row. */
    static final ClimateSource STEP = (x, z, o) -> {
        boolean sea = x < 0;
        o.water = sea; o.height = sea ? -50 : 40; o.tempC = sea ? 25 : 5;
        o.rain = 0.6f; o.sun = 0.6f; o.windU = 0; o.windV = 0; o.forest = sea ? 0 : 0.3f;
    };

    private static void run(WeatherWorld w, double days) {
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0, n = (int) Math.round(days / step); i < n; i++) w.step(w.active.day + step);
    }

    @Test
    void sameSeedGivesSameState() {
        WeatherWorld a = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 5, 30);
        WeatherWorld b = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 5, 30);
        run(a, 0.5);
        run(b, 0.5);
        assertArrayEquals(a.active.t, b.active.t);
        assertArrayEquals(a.active.p, b.active.p);
        assertArrayEquals(a.background.p, b.background.p);
    }

    /**
     * With no weather yet (both grids at their climate), the coupling must not invent a temperature anomaly at a
     * coast: the active grid's edge cells next to the coast should stay near their own climate, like a stand-alone grid.
     */
    @Test
    void coastDoesNotInventAnAnomalyAtTheEdge() {
        // Midday-ish start so the diurnal cycle is small differences between the two runs only.
        WeatherWorld w = new WeatherWorld(STEP, 0, 0, 3, 24.0);
        AtmosphereGrid alone = new AtmosphereGrid(STEP, WeatherSettings.DEFAULT, 0, 0, 4, 24.0);
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0; i < 300; i++) { w.step(w.active.day + step); alone.step(alone.day + step); }
        AtmosphereGrid a = w.active;
        double worst = 0;
        for (int dx : new int[] {-640, -384, -128, 128, 384, 640}) {
            int k = a.cellAt(dx, a.originZ + 10); // top edge row
            int ka = alone.cellAt(dx, alone.originZ + 10);
            worst = Math.max(worst, Math.abs(a.t[k] - alone.t[ka]));
        }
        assertTrue(worst < 2.5, "edge cells near the coast differ from the stand-alone grid by " + worst + " °C");
    }

    @Test
    void lowFromTheBackgroundDriftsIntoTheActiveGrid() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 1, 24);
        w.background.lows.clear();
        // A low well outside the active grid (±4,096) but inside the background (±16,384).
        AtmosphereGrid.Low l = new AtmosphereGrid.Low(-12000, 0, 25, 4000, false);
        w.background.lows.add(l);
        double x0 = l.x;
        run(w, 0.05);
        assertTrue(w.background.lows.contains(l) || l.depth < 1, "low kept while inside the background");
        assertTrue(l.x > x0, "low drifts east with the westerly upper wind: " + x0 + " -> " + l.x);
        assertEquals(w.background.lows, w.active.activeLows());
    }

    @Test
    void recentreFarKeepsBothGridsCoupledAndBounded() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 2, 10);
        run(w, 0.05);
        w.recentre(12000, -12000);
        AtmosphereGrid a = w.active, b = w.background;
        int ka = b.cellAt(a.originX, a.originZ), kb = b.cellAt(a.originX + a.n * a.cs - 1, a.originZ + a.n * a.cs - 1);
        assertTrue(ka >= 0 && kb >= 0, "background covers the active grid after a 12k teleport");
        run(w, 0.2);
        for (int k = 0; k < a.t.length; k++) {
            assertTrue(Float.isFinite(a.t[k]) && Float.isFinite(a.q[k]) && a.q[k] >= 0, "k=" + k);
            assertTrue(a.p[k] > 900 && a.p[k] < 1100);
        }
    }

    /** The same low gives the same wind on a 256-block grid and a 1,024-block grid (gradients are per block, not per cell). */
    @Test
    void lowWindDoesNotDependOnCellSize() {
        ClimateSource calm = (x, z, o) -> {
            o.water = true; o.height = -50; o.tempC = 15; o.rain = 0.5f; o.sun = 0.5f; o.windU = 0; o.windV = 0; o.forest = 0;
        };
        AtmosphereGrid fine = new AtmosphereGrid(calm, WeatherSettings.DEFAULT, 0, 0, 1, 24);
        AtmosphereGrid coarse = new AtmosphereGrid(calm, WeatherSettings.BACKGROUND, 0, 0, 1, 24);
        fine.setParent(coarse); // fine reads coarse's lows and does not spawn its own
        coarse.lows.clear();
        coarse.lows.add(new AtmosphereGrid.Low(0, 0, 30, 6000, false));
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0; i < 150; i++) { coarse.step(coarse.day + step); coarse.lows.get(0).x = 0; coarse.lows.get(0).z = 0; fine.step(fine.day + step); }
        double x = 3000, z = 0;
        double wf = Math.hypot(fine.sampleAt(fine.u, x, z), fine.sampleAt(fine.v, x, z));
        double wc = Math.hypot(coarse.sampleAt(coarse.u, x, z), coarse.sampleAt(coarse.v, x, z));
        assertTrue(wf > 0.1, "the low makes wind: " + wf);
        assertTrue(wc < 1.6 * wf && wc > wf / 1.6, "fine " + wf + " coarse " + wc);
    }
}
