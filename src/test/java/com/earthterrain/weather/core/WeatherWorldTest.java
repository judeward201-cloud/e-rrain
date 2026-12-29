package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Coupling between the active grid and the 1,024-block background grid. */
class WeatherWorldTest {
    private static void run(WeatherWorld w, double days) {
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0, n = (int) Math.round(days / step); i < n; i++) w.step(w.active.day + step);
    }

    @Test
    void backgroundCoversTheActiveGrid() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COAST, 5000, -3000, 1, 24);
        AtmosphereGrid a = w.active, b = w.background;
        assertEquals(1024, b.cs);
        assertTrue(b.cellAt(a.originX, a.originZ) >= 0 && b.cellAt(a.originX + a.n * a.cs - 1, a.originZ + a.n * a.cs - 1) >= 0);
        w.recentre(40000, 40000);
        assertTrue(b.cellAt(a.originX, a.originZ) >= 0, "still covered after recentring");
    }

    @Test
    void activeGridUsesTheBackgroundLows() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 1, 24);
        assertSame(w.background.lows, w.active.activeLows());
        // A deep low over the active grid lowers its pressure there.
        w.background.lows.add(newLow(0, 0, 30, 4000));
        run(w, 0.01);
        int k = w.active.cellAt(0, 0);
        assertTrue(w.active.p[k] < 995, "p=" + w.active.p[k]);
    }

    @Test
    void edgesFollowTheBackgroundAnomaly() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COLD, 0, 0, 1, 24);
        run(w, 0.05);
        // Warm the background by 10 °C: the active grid's edge follows quickly, its centre slowly.
        for (int k = 0; k < w.background.t.length; k++) w.background.t[k] += 10;
        AtmosphereGrid a = w.active;
        int edge = a.cellAt(a.originX + 10, a.originZ + a.n * a.cs / 2), centre = a.cellAt(0, 0);
        float e0 = a.t[edge], c0 = a.t[centre];
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0; i < 150; i++) { a.step(a.day + step); } // active only: the background keeps its warm anomaly
        assertTrue(a.t[edge] - e0 > 3, "edge warmed " + (a.t[edge] - e0));
        assertTrue(a.t[edge] - e0 > a.t[centre] - c0, "edge leads the centre");
    }

    @Test
    void coupledRunStaysBounded() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COAST, 0, 0, 2, 0);
        for (int d = 1; d <= 30; d++) {
            w.step(d);
            for (int k = 0; k < w.active.t.length; k++) {
                assertTrue(Float.isFinite(w.active.t[k]) && Math.abs(w.active.t[k]) < 60);
                assertTrue(w.active.p[k] > 900 && w.active.p[k] < 1100);
            }
        }
    }

    private static AtmosphereGrid.Low newLow(double x, double z, double depth, double r) {
        return new AtmosphereGrid.Low(x, z, depth, r, false);
    }
}
