package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Checker's cases for the weather fixes branch (G2.1.6 lows don't stack, G2.4.3 trend restarts). */
class WeatherFixesCheckTest {
    private static void stepFor(AtmosphereGrid g, double days) {
        double step = 2.0 / Season.DAY_SECONDS;
        for (int i = 0, steps = (int) Math.round(days / step); i < steps; i++) g.step(g.day + step);
    }

    /** Normal play (steps of 2 s) still yields a real trend at each 3-hour boundary: the restart must not zero it always. */
    @Test
    void trendStillComputedInNormalPlay() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 7, 24);
        stepFor(g, 1.0); // eight 3-hour boundaries
        float maxAbs = 0;
        for (float tr : g.pTrend) {
            assertTrue(Float.isFinite(tr));
            maxAbs = Math.max(maxAbs, Math.abs(tr));
        }
        assertTrue(maxAbs > 1e-4, "trend is always 0 in normal play");
    }

    /** /time set backwards then forward again: the first boundary afterwards restarts the trend. */
    @Test
    void trendRestartsAfterTimeGoesBackwards() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 7, 24);
        stepFor(g, 0.5);
        g.step(g.day - 2); // dt < 0: nothing simulated
        g.step(g.day + 0.2); // crosses at least one 3-hour boundary, far from the old slot
        for (float tr : g.pTrend) assertEquals(0, tr, 1e-6);
    }

    /** One jump that crosses exactly one boundary is still a valid 3-hour trend (not restarted). */
    @Test
    void singleSlotStepKeepsTrend() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 7, 24);
        stepFor(g, 0.5);
        g.step(Math.floor(g.day * 8 + 1) / 8 + 0.01);
        boolean any = false;
        for (float tr : g.pTrend) any |= Math.abs(tr) > 1e-5;
        assertTrue(any, "a one-slot step must keep the trend");
    }

    /** Over many simulated days and seeds, no newly spawned low lies within an existing low's radius. */
    @Test
    void spawnedLowsNeverStackOverManyDays() {
        int spawned = 0;
        for (long seed = 1; seed <= 6; seed++) {
            AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.BACKGROUND, 0, 0, seed, 0);
            double step = 30.0 / Season.DAY_SECONDS;
            for (int i = 0; i < (int) (20 / step); i++) {
                Map<AtmosphereGrid.Low, Boolean> before = new IdentityHashMap<>();
                for (AtmosphereGrid.Low l : g.lows) before.put(l, true);
                g.step(g.day + step);
                List<AtmosphereGrid.Low> old = new ArrayList<>(), fresh = new ArrayList<>();
                for (AtmosphereGrid.Low l : g.lows) (before.containsKey(l) ? old : fresh).add(l);
                for (AtmosphereGrid.Low f : fresh) {
                    spawned++;
                    for (AtmosphereGrid.Low o : old) {
                        // Old lows drift a little in the same substep after the spawn: allow one cell of slack.
                        double d = Math.hypot(o.x - f.x, o.z - f.z);
                        assertTrue(d >= o.radius - g.cs, "seed " + seed + " day " + g.day + ": new low " + d + " from one of radius " + o.radius);
                    }
                }
            }
        }
        assertTrue(spawned > 0, "no lows spawned: test exercised nothing");
    }
}
