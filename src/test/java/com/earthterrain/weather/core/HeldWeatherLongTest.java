package com.earthterrain.weather.core;

import static com.earthterrain.weather.core.HeldWeatherTest.A;
import static com.earthterrain.weather.core.HeldWeatherTest.STEP;
import static com.earthterrain.weather.core.HeldWeatherTest.is;
import static com.earthterrain.weather.core.HeldWeatherTest.running;
import static com.earthterrain.weather.core.HeldWeatherTest.step;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.SurfaceWeather.Snapshots;
import com.earthterrain.weather.core.WeatherGrids.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** /weather with a duration, step by step through all of it (G2.2.5.1). */
@Tag("slow")
class HeldWeatherLongTest {
    private static ClimateSource climate(float temp) {
        return (x, z, o) -> {
            AtmosphereGridTest.COLD.sample(x, z, o);
            o.tempC = temp;
        };
    }

    @Test
    void inTheCold() {
        holds(-15);
    }

    @Test
    void inMildAir() {
        holds(8);
    }

    @Test
    void inTheHeat() {
        holds(28);
    }

    private static void holds(float temp) {
        double days = 0.75; // 15 minutes, longer than any one-time push lasts
        for (Order o : Order.values()) {
            WeatherGrids w = running(climate(temp), 3, A);
            assertTrue(w.order(0, 0, o, days, "a"));
            String what = o + " at " + temp + " °C, update ";
            int n = (int) Math.round(days / STEP);
            for (int i = 1; i < n; i++) {
                Snapshots s = step(w, false, A);
                if (i > 5) assertTrue(is(s, o, 0, 0), what + i);
            }
            assertNotNull(w.heldAt(0, 0));
            // Nothing jumps when it ends: rain and cloud change little by little.
            AtmosphereGrid g = w.actives().get(0);
            int k = g.cellAt(0, 0);
            float rain = g.precip[k], cover = g.cover[k];
            for (int i = 0; i < 150; i++) {
                step(w, false, A);
                assertTrue(Math.abs(g.precip[k] - rain) < 0.4 && Math.abs(g.cover[k] - cover) < 0.4, what + "after the end " + i + ": " + rain + " to " + g.precip[k]);
                rain = g.precip[k]; cover = g.cover[k];
            }
            assertNull(w.heldAt(0, 0));
            // Hot, wet air thunders on by itself for a while: aHeldStormInTheHeatEndsLikeAnyOther.
            if (o == Order.THUNDER && temp < 20) assertFalse(new Snapshots(w.actives()).thunderAt(0, 0), "the held storm is over");
        }
    }

    /** Share of the time it thunders, per 5 minutes after the same moment: untouched, after a one-time storm, after a held one. */
    @Test
    void aHeldStormInTheHeatEndsLikeAnyOther() throws java.io.IOException {
        StringBuilder log = new StringBuilder();
        int[][] sum = new int[3][6];
        for (long seed = 3; seed <= 6; seed++) for (int kind = 0; kind < 3; kind++) {
            WeatherGrids w = running(climate(28), seed, A);
            if (kind == 2) w.order(0, 0, Order.THUNDER, 0.25, "a");
            for (int i = 0; i < 150; i++) {
                if (kind == 1 && i == 145) w.order(0, 0, Order.THUNDER);
                step(w, false, A);
            }
            log.append("seed ").append(seed).append(new String[] {" none", " once", " held"}[kind]);
            for (int bin = 0; bin < 6; bin++) {
                int n = 0;
                for (int i = 0; i < 150; i++) if (step(w, false, A).thunderAt(0, 0)) n++;
                sum[kind][bin] += n;
                log.append(String.format(" %3d%%", n * 100 / 150));
            }
            log.append('\n');
        }
        log.append(java.util.Arrays.deepToString(sum));
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/held-storm-end.txt"), log);
        for (int bin = 1; bin < 6; bin++) assertTrue(sum[2][bin] <= Math.max(sum[0][bin], sum[1][bin]) + 60, log.toString()); // 10% of the time
    }
}
