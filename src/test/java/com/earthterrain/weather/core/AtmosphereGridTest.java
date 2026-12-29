package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Behaviour of the atmosphere on simple synthetic climates. */
class AtmosphereGridTest {
    /** West half sea, east half land; a ridge running north-south at x = 1,000-1,500; wind blowing east. */
    static final ClimateSource COAST = (x, z, o) -> {
        boolean sea = x < 0;
        o.water = sea;
        o.height = sea ? -50 : (x > 1000 && x < 1500 ? 900 : 40);
        o.tempC = sea ? 18 : 18 - o.height * 0.0065f;
        o.rain = sea ? 0.8f : 0.5f;
        o.sun = 0.7f;
        o.windU = 0.6f;
        o.windV = 0;
        o.forest = sea ? 0 : 0.3f;
    };

    static final ClimateSource COLD = (x, z, o) -> {
        o.water = false; o.height = 200; o.tempC = -12; o.rain = 0.6f; o.sun = 0.5f;
        o.windU = 0.3f; o.windV = 0.1f; o.forest = 0.5f;
    };

    private static AtmosphereGrid run(ClimateSource src, double startDay, double days) {
        AtmosphereGrid g = new AtmosphereGrid(src, WeatherSettings.DEFAULT, 0, 0, 7, startDay);
        double step = 2.0 / Season.DAY_SECONDS;
        int steps = (int) Math.round(days / step);
        for (int i = 0; i < steps; i++) g.step(g.day + step);
        return g;
    }

    @Test
    void sameSeedAndInputsGiveSameState() {
        AtmosphereGrid a = run(COAST, 24, 1), b = run(COAST, 24, 1);
        assertArrayEquals(a.t, b.t);
        assertArrayEquals(a.precip, b.precip);
    }

    @Test
    void staysFiniteAndBoundedOverAYear() {
        AtmosphereGrid g = new AtmosphereGrid(COAST, WeatherSettings.DEFAULT, 0, 0, 1, 0);
        for (int d = 1; d <= 96; d++) {
            g.step(d); // one big jump per day exercises the sub-stepping
            for (int k = 0; k < g.n * g.n; k++) {
                assertTrue(Float.isFinite(g.t[k]) && g.t[k] > -60 && g.t[k] < 60, "t=" + g.t[k] + " day " + d);
                assertTrue(g.q[k] >= 0 && g.q[k] < 60, "q=" + g.q[k]);
                assertTrue(g.cloud[k] >= 0 && Float.isFinite(g.cloud[k]), "cloud=" + g.cloud[k]);
                assertTrue(g.p[k] > 900 && g.p[k] < 1100, "p=" + g.p[k]);
            }
        }
    }

    @Test
    void temperatureFollowsTheClimateMean() {
        AtmosphereGrid g = run(COAST, 0, 3);
        int k = g.cellAt(3000, 0); // inland lowland
        assertEquals(g.climateTempAt(k), g.t[k], 8, "relaxes toward the seasonal climate");
    }

    @Test
    void landSwingsMoreThanSeaBetweenDayAndNight() {
        AtmosphereGrid g = run(COAST, 24, 2);
        int land = g.cellAt(3000, 0), sea = g.cellAt(-3000, 0);
        float landMin = 99, landMax = -99, seaMin = 99, seaMax = -99;
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0; i < Season.DAY_SECONDS / 2; i++) {
            g.step(g.day + step);
            landMin = Math.min(landMin, g.t[land]); landMax = Math.max(landMax, g.t[land]);
            seaMin = Math.min(seaMin, g.t[sea]); seaMax = Math.max(seaMax, g.t[sea]);
        }
        assertTrue(landMax - landMin > 2 * (seaMax - seaMin), "land " + (landMax - landMin) + " sea " + (seaMax - seaMin));
    }

    @Test
    void summerIsWarmerThanWinterInland() {
        AtmosphereGrid summer = run(COAST, 22, 2), winter = run(COAST, 70, 2);
        int k = summer.cellAt(3000, 0);
        assertTrue(summer.t[k] > winter.t[k] + 5, summer.t[k] + " vs " + winter.t[k]);
    }

    @Test
    void windwardSlopeGetsMoreRainThanLee() {
        AtmosphereGrid g = new AtmosphereGrid(COAST, WeatherSettings.DEFAULT, 0, 0, 3, 24);
        double step = 2.0 / Season.DAY_SECONDS, windward = 0, lee = 0;
        for (int i = 0; i < 3 * Season.DAY_SECONDS / 2; i++) {
            g.step(g.day + step);
            windward += g.precip[g.cellAt(1000, 0)] + g.cloud[g.cellAt(1000, 0)];
            lee += g.precip[g.cellAt(1800, 0)] + g.cloud[g.cellAt(1800, 0)];
        }
        assertTrue(windward > lee, "windward " + windward + " lee " + lee);
    }

    @Test
    void coldClimateSnowsAndBuildsSnowpack() {
        AtmosphereGrid g = run(COLD, 70, 4);
        boolean anyRainType = false;
        float snow = 0;
        for (int k = 0; k < g.n * g.n; k++) {
            if (g.ptype[k] == AtmosphereGrid.RAIN) anyRainType = true;
            snow = Math.max(snow, g.snow[k]);
        }
        assertTrue(!anyRainType, "no liquid rain at -12 °C");
        assertTrue(snow > 0, "snowpack exists");
    }

    @Test
    void shiftKeepsStateUnderTheSameBlocks() {
        AtmosphereGrid g = run(COAST, 24, 0.5);
        float before = g.t[g.cellAt(2000, 512)];
        g.shift(3, -2);
        assertEquals(before, g.t[g.cellAt(2000, 512)], 1e-6);
        g.recentre(30000, 0);
        assertTrue(g.cellAt(30000, 0) >= 0);
    }

    @Test
    void seasonFactor() {
        assertEquals(1, Season.factor(36, 96), 1e-9); // hottest in mid-summer
        assertEquals(-1, Season.factor(84, 96), 1e-9); // coldest in mid-winter
        assertEquals(0, Season.factor(12, 96), 1e-9); // mid-spring is average
        assertEquals(1, Season.lagged(48, 96, 0.125), 1e-9); // the sea: as summer ends
        assertEquals("summer", Season.name(30, 96));
        assertEquals(0, Season.sunHeight(0.75), 1e-9);
    }

    @Test
    void newLowsDoNotStackOnExistingOnes() {
        AtmosphereGrid g = new AtmosphereGrid(COAST, WeatherSettings.BACKGROUND, 0, 0, 5, 24);
        int k = (g.n / 2) * g.n + g.n / 2;
        double x = g.originX + (k % g.n + 0.5) * g.cs, z = g.originZ + (k / g.n + 0.5) * g.cs;
        g.lows.clear();
        assertTrue(!g.nearLow(k));
        g.lows.add(new AtmosphereGrid.Low(x, z, 5, 6 * g.cs, false));
        assertTrue(g.nearLow(k));
        assertTrue(g.nearLow(k + 1));
        assertTrue(!g.nearLow(0));
    }

    @Test
    void pressureTrendRestartsAfterATimeJump() {
        AtmosphereGrid g = run(COAST, 24, 0.5);
        g.step(g.day + 3); // /time set or sleeping: three days in one go
        for (float tr : g.pTrend) assertEquals(0, tr, 1e-6);
    }

    /** Sea everywhere, cool in the north (z < 0) and 31 °C in the south, wind blowing south from the cool water. */
    static final ClimateSource SEA_GRADIENT = (x, z, o) -> {
        o.water = true; o.height = -40; o.tempC = (float) (z < 0 ? 20 : 31); o.rain = 0.8f; o.sun = 0.7f;
        o.windU = 0; o.windV = 0.8f; o.forest = 0;
    };

    @Test
    void windDoesNotDragAWarmCoastFarBelowItsClimate() {
        AtmosphereGrid g = run(SEA_GRADIENT, 24, 2);
        int k = (g.n - 4) * g.n + g.n / 2; // well inside the warm half
        assertTrue(Math.abs(g.t[k] - g.climateTempAt(k)) < 3, "t " + g.t[k] + " climate " + g.climateTempAt(k));
    }

    @Test
    void surfaceWindIsCapped() {
        AtmosphereGrid g = run(COAST, 24, 2);
        for (int k = 0; k < g.n * g.n; k++) assertTrue(Math.hypot(g.u[k], g.v[k]) <= AtmosphereGrid.MAX_WIND + 1e-3);
    }

    @Test
    void lowsMoveDeepenThenFill() {
        AtmosphereGrid g = new AtmosphereGrid(COLD, WeatherSettings.BACKGROUND, 0, 0, 3, 24);
        g.lows.clear();
        AtmosphereGrid.Low l = new AtmosphereGrid.Low(0, 0, 6, 6 * g.cs, false);
        g.lows.add(l);
        double step = 2.0 / Season.DAY_SECONDS;
        double peak = 0;
        for (int i = 0; i < Season.DAY_SECONDS / 2; i++) { g.step(g.day + step); peak = Math.max(peak, l.depth); }
        assertTrue(Math.hypot(l.x, l.z) > 10_000, "a low should travel >10 km a day, moved " + Math.hypot(l.x, l.z));
        assertTrue(peak > 12, "deepens in its first day: " + peak);
        for (int i = 0; i < 3 * Season.DAY_SECONDS / 2; i++) g.step(g.day + step);
        assertTrue(!g.lows.contains(l) || l.depth < peak / 2, "fills after the first day");
    }

    /** Flat, humid, calm land: radiation fog should form on clear nights. */
    static final ClimateSource DAMP_VALLEY = (x, z, o) -> {
        o.water = false; o.height = 60; o.tempC = 9; o.rain = 1.2f; o.sun = 0.5f; o.windU = 0.05f; o.windV = 0; o.forest = 0.2f;
    };

    @Test
    void fogFormsOnCalmDampNights() {
        AtmosphereGrid g = new AtmosphereGrid(DAMP_VALLEY, WeatherSettings.DEFAULT, 0, 0, 2, 60);
        double step = 2.0 / Season.DAY_SECONDS, most = 0;
        for (int i = 0; i < 3 * Season.DAY_SECONDS / 2; i++) {
            g.step(g.day + step);
            for (float f : g.fog) most = Math.max(most, f);
        }
        assertTrue(most > 0.5, "fog max " + most);
    }

    /** Light westerly: a deep low's own inflow dominates the wind of its cell. */
    static final ClimateSource LIGHT_WIND = (x, z, o) -> {
        o.water = false; o.height = 70; o.tempC = 12; o.rain = 0.6f; o.sun = 0.6f; o.windU = 0.25f; o.windV = 0; o.forest = 0.2f;
    };

    /** Checker: lows were steered by their own cell's wind (their own inflow) and sat on a cell border for days. */
    @Test
    void deepLowIsNotTrappedByItsOwnInflow() {
        for (double[] start : new double[][] {{300, 300}, {1000, -40}, {-1030, 5000}}) {
            AtmosphereGrid g = new AtmosphereGrid(LIGHT_WIND, WeatherSettings.BACKGROUND, 0, 0, 3, 24);
            g.lows.clear();
            AtmosphereGrid.Low l = new AtmosphereGrid.Low(start[0], start[1], 20, 6 * g.cs, false);
            l.age = 0.5;
            g.lows.add(l);
            double step = 2.0 / Season.DAY_SECONDS;
            java.util.Set<Integer> cells = new java.util.HashSet<>();
            for (int i = 0; i < Season.DAY_SECONDS / 4; i++) { // half a day
                g.step(g.day + step);
                if (!g.lows.contains(l)) break;
                cells.add(g.cellAt(l.x, l.z));
            }
            double moved = Math.hypot(l.x - start[0], l.z - start[1]);
            assertTrue(moved > 4_000, "a deep low in light wind should travel >4 km in half a day, moved " + moved + " from " + start[0] + "," + start[1]);
            assertTrue(cells.size() >= 4, "crosses several cells, visited " + cells.size());
        }
    }

    /** Winds that meet along x = 0 (a basin or a convergence line). */
    static final ClimateSource CONVERGING = (x, z, o) -> {
        o.water = false; o.height = 70; o.tempC = 12; o.rain = 0.6f; o.sun = 0.6f;
        o.windU = x < 0 ? 0.5f : -0.5f; o.windV = 0.1f; o.forest = 0.2f;
    };

    /** Checker: where the steering wind converged a low turned round every step and sat on one cell corner for days. */
    @Test
    void lowCrossesAConvergenceLine() {
        AtmosphereGrid g = new AtmosphereGrid(CONVERGING, WeatherSettings.BACKGROUND, 0, 0, 3, 24);
        g.lows.clear();
        AtmosphereGrid.Low l = new AtmosphereGrid.Low(-3000, 500, 15, 6 * g.cs, false);
        l.age = 0.5;
        g.lows.add(l);
        double step = 2.0 / Season.DAY_SECONDS, maxFromStart = 0;
        double[] lastQuarter = null;
        double quarterMove = Double.MAX_VALUE;
        for (int i = 0; i < Season.DAY_SECONDS / 2 && g.lows.contains(l); i++) {
            g.step(g.day + step);
            maxFromStart = Math.max(maxFromStart, Math.hypot(l.x + 3000, l.z - 500));
            if (i % 150 == 0) { // every quarter day
                if (lastQuarter != null) quarterMove = Math.min(quarterMove, Math.hypot(l.x - lastQuarter[0], l.z - lastQuarter[1]));
                lastQuarter = new double[] {l.x, l.z};
            }
        }
        assertTrue(maxFromStart > 8_000, "should move well past the convergence line, got " + maxFromStart);
        assertTrue(quarterMove > 1_500, "should keep moving every quarter day, slowest " + quarterMove);
    }

    @Test
    void lowsThatMeetMerge() {
        AtmosphereGrid g = new AtmosphereGrid(COLD, WeatherSettings.BACKGROUND, 0, 0, 3, 24);
        g.lows.clear();
        g.lows.add(new AtmosphereGrid.Low(500, 500, 14, 6 * g.cs, false));
        g.lows.add(new AtmosphereGrid.Low(900, 300, 10, 6 * g.cs, false));
        g.step(g.day + 2.0 / Season.DAY_SECONDS);
        assertEquals(1, g.lows.size(), "two lows on one spot should merge");
        assertTrue(g.lows.get(0).depth < 28.01 && g.lows.get(0).depth > 14, "keeps the deeper one, a bit deeper: " + g.lows.get(0).depth);
    }
}
