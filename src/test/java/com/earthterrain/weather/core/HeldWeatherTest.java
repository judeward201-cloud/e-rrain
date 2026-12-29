package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.SurfaceWeather.Snapshots;
import com.earthterrain.weather.core.WeatherGrids.Order;
import com.earthterrain.weather.core.WeatherGrids.Player;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** /weather with a duration, and weather frozen by doWeatherCycle false (G2.2.5.1). */
class HeldWeatherTest {
    static final double STEP = 2 / Season.DAY_SECONDS;
    static final WeatherGrids.Ready YES = (a, b, c, d) -> true;
    static final Player A = new Player("a", 0, 0), FAR = new Player("b", 100_000, 0);

    private static WeatherGrids grids(ClimateSource src, long seed) {
        return new WeatherGrids(src, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, seed);
    }

    static WeatherGrids running(ClimateSource src, long seed, Player... p) {
        WeatherGrids w = grids(src, seed);
        for (int i = 0; i < 200; i++) step(w, false, p);
        return w;
    }

    static Snapshots step(WeatherGrids w, boolean frozen, Player... p) {
        w.advance(List.of(p), Double.isNaN(w.day()) ? 24.3 : w.day() + STEP, YES, frozen);
        return new Snapshots(w.actives());
    }

    static boolean is(Snapshots s, Order o, int x, int z) {
        boolean falls = s.kindAt(x, 0, z) != PrecipKind.NONE, thunder = s.thunderAt(x, z);
        return switch (o) {
            case CLEAR -> !falls && !thunder;
            case RAIN -> falls && !thunder;
            case THUNDER -> falls && thunder;
        };
    }

    @Test
    void skippedTimeCounts() {
        WeatherGrids w = running(AtmosphereGridTest.COAST, 3, A);
        w.order(0, 0, Order.RAIN, 1, "a");
        w.advance(List.of(A), w.day() + 0.5, YES); // a night's sleep
        assertEquals(0.5, w.heldAt(0, 0).left(), 1e-6);
        assertTrue(is(step(w, false, A), Order.RAIN, 0, 0)); // after a normal step: in the jump's 1-minute pieces wind blows the held cloud off
        w.advance(List.of(A), w.day() + 0.6, YES);
        assertNull(w.heldAt(0, 0));
    }

    @Test
    void goesAlongWithItsPlayerAndLeavesOthersAlone() {
        WeatherGrids w = running(AtmosphereGridTest.COAST, 4, A, FAR);
        w.order(0, 0, Order.RAIN, 1, "a");
        w.order(100_000, 0, Order.CLEAR, 1, "b");
        for (int i = 1; i <= 200; i++) {
            int x = i * 40;
            Snapshots s = step(w, false, new Player("a", x, 0), FAR);
            if (i <= 5) continue;
            assertTrue(is(s, Order.RAIN, x, 0), "rain at the walker, update " + i);
            assertTrue(is(s, Order.CLEAR, 100_000, 0), "clear at the other, update " + i);
        }
        assertNull(w.heldAt(0, 0), "it left with its player");
    }

    @Test
    void theLastCommandWins() {
        WeatherGrids w = running(AtmosphereGridTest.COAST, 5, A);
        w.order(0, 0, Order.RAIN, 1, "a");
        for (int i = 0; i < 10; i++) step(w, false, A);
        w.order(300, 0, Order.CLEAR); // by somebody else, once
        assertNull(w.heldAt(0, 0));
        for (int i = 0; i < 5; i++) step(w, false, A);
        assertTrue(is(step(w, false, A), Order.CLEAR, 0, 0));
    }

    @Test
    void frozenWeatherStaysAsItIs() {
        WeatherGrids w = running(AtmosphereGridTest.COAST, 6, A, FAR);
        AtmosphereGrid a = w.activeAt(0, 0), b = w.activeAt(100_000, 0), back = w.backgroundAt(0, 0);
        float[][] was = {a.t.clone(), a.precip.clone(), a.snow.clone(), b.t.clone(), b.cloud.clone(), back.p.clone()};
        double day = w.day();
        for (int i = 0; i < 100; i++) step(w, true, A, FAR);
        w.advance(List.of(A, FAR), w.day() + 3, YES, true); // days may pass too
        float[][] is = {a.t, a.precip, a.snow, b.t, b.cloud, back.p};
        for (int i = 0; i < was.length; i++) assertArrayEquals(was[i], is[i]);
        assertTrue(w.day() > day + 3, "the date goes on");
        // It goes on from there, without catching up on the days it stood still.
        step(w, false, A, FAR);
        assertEquals(was[0][a.cellAt(0, 0)], a.t[a.cellAt(0, 0)], 0.5);
        assertNull(a.skipped);
    }

    @Test
    void ordersWorkWhileFrozenAndStay() {
        for (boolean clock : new boolean[] {true, false}) for (Order o : new Order[] {Order.THUNDER, Order.CLEAR, Order.RAIN}) {
            WeatherGrids w = running(AtmosphereGridTest.COAST, 7, A);
            w.order(0, 0, o, o == Order.RAIN ? 0.01 : 0, "a");
            for (int i = 0; i < 100; i++) {
                // With the day clock stopped (doDaylightCycle false) nothing moves either.
                w.advance(List.of(A), clock ? w.day() + STEP : w.day(), YES, clock);
                assertTrue(is(new Snapshots(w.actives()), o, 0, 0), o + " update " + i);
            }
            if (o == Order.RAIN) assertEquals(0.01, w.heldAt(0, 0).left(), 1e-9, "its time waits");
        }
    }

    /** Walking on under frozen weather: what was there stays, and new ground gets clouds and wind like any other. */
    @Test
    void newGroundGetsWeatherWhileFrozen() {
        WeatherGrids w = running(AtmosphereGridTest.COAST, 8, A);
        AtmosphereGrid g = w.activeAt(0, 0);
        double x = 1300, z = 100;
        float t = g.sampleAt(g.t, x, z), rain = g.sampleAt(g.precip, x, z), p = g.sampleAt(g.p, x, z);
        int origin = g.originX;
        for (int i = 1; i <= 40; i++) step(w, true, new Player("a", i * 60, 0));
        assertTrue(g.originX > origin, "the grid followed");
        assertEquals(t, g.sampleAt(g.t, x, z), 1e-4);
        assertEquals(rain, g.sampleAt(g.precip, x, z), 1e-4);
        assertEquals(p, g.sampleAt(g.p, x, z), 1e-2);
        int edge = g.n / 2 * g.n + g.n - 1;
        assertTrue(Math.abs(g.u[edge]) + Math.abs(g.v[edge]) > 0 && g.cloudTop[edge] > 0, "the new edge has weather");
        Player far = new Player("c", 60_000, 5_000); // a player turns up far away
        step(w, true, new Player("a", 2400, 0), far);
        AtmosphereGrid c = w.activeAt(60_000, 5_000);
        assertTrue(c.cloudBase[c.cellAt(60_000, 5_000)] > 0);
        assertEquals(t, g.sampleAt(g.t, x, z), 1e-4);
    }

    @Test
    void survivesARestart(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("earth_terrain/weather.dat");
        WeatherGrids w = running(AtmosphereGridTest.COAST, 9, A, FAR);
        w.order(0, 0, Order.THUNDER, 1, "a");
        w.order(100_000, 0, Order.CLEAR, 2, null);
        for (int i = 0; i < 20; i++) step(w, false, A, FAR);
        WeatherSave.write(f, w, 0);
        WeatherGrids r = grids(AtmosphereGridTest.COAST, 77);
        WeatherSave.read(f, r);
        assertEquals(w.heldAt(0, 0).left(), r.heldAt(0, 0).left());
        assertEquals(Order.CLEAR, r.heldAt(100_000, 0).order());
        r.advance(List.of(A, FAR), w.day(), YES);
        for (int i = 0; i < 100; i++) {
            Snapshots s = step(r, false, A, FAR);
            assertTrue(is(s, Order.THUNDER, 0, 0) && is(s, Order.CLEAR, 100_000, 0), "update " + i);
        }
        // Frozen at the restart, days later: still the saved weather.
        WeatherGrids z = grids(AtmosphereGridTest.COAST, 78);
        WeatherSave.read(f, z);
        z.advance(List.of(A, FAR), w.day() + 5, YES, true);
        assertArrayEquals(w.activeAt(0, 0).t, z.activeAt(0, 0).t);
        assertArrayEquals(w.activeAt(0, 0).precip, z.activeAt(0, 0).precip);
    }

    /** A file from before held weather ends after the grids. */
    @Test
    void readsFilesWithoutHeldWeather(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("earth_terrain/weather.dat");
        WeatherGrids w = running(AtmosphereGridTest.COAST, 10, A);
        WeatherSave.write(f, w, 2.5);
        byte[] all;
        try (GZIPInputStream in = new GZIPInputStream(Files.newInputStream(f))) { all = in.readAllBytes(); }
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(f)))) {
            out.write(all, 0, all.length - 4); // the count of held weathers, 0
        }
        WeatherGrids r = grids(AtmosphereGridTest.COAST, 11);
        WeatherSave.read(f, r);
        r.advance(List.of(A), w.day(), YES);
        assertArrayEquals(w.activeAt(0, 0).t, r.activeAt(0, 0).t);
        assertNull(r.heldAt(0, 0));
    }

    /** Writes what a step costs with and without held weather (see the vault note). */
    @Test
    void heldWeatherIsCheap() throws IOException {
        WeatherGrids w = running(AtmosphereGridTest.COAST, 12, A);
        double without = millis(w);
        w.order(0, 0, Order.RAIN, 100, "a");
        double with = millis(w);
        Files.writeString(Path.of("build/held-weather-cost.txt"), String.format("%.3f ms a step, %.3f ms with held rain%n", without, with));
        assertTrue(with < 5 * without + 5, with + " ms, " + without + " without"); // generous: the computer is shared
    }

    private static double millis(WeatherGrids w) {
        double best = 1e9;
        for (int round = 0; round < 6; round++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < 50; i++) w.advance(List.of(A), w.day() + STEP, YES);
            best = Math.min(best, (System.nanoTime() - t0) / 50e6);
        }
        return best;
    }
}
