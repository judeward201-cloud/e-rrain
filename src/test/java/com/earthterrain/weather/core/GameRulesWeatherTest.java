package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.SurfaceWeather.Snapshots;
import com.earthterrain.weather.core.WeatherGrids.Order;
import com.earthterrain.weather.core.WeatherGrids.Player;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the game's rules are told about the weather at a place (G2.2.5). */
class GameRulesWeatherTest {
    static final double STEP = 2 / Season.DAY_SECONDS;

    private static AtmosphereGrid grid() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 1, 24);
        Arrays.fill(g.cloudTop, 2000);
        Arrays.fill(g.t, 10);
        return g;
    }

    private static void fill(AtmosphereGrid g, byte type, double precip, double instab) {
        Arrays.fill(g.ptype, type);
        Arrays.fill(g.precip, (float) precip);
        Arrays.fill(g.instab, (float) instab);
    }

    private static Snapshots of(AtmosphereGrid... g) {
        return new Snapshots(List.of(g));
    }

    @Test
    void nothingFallsFromADrySkyOrOutsideTheGrid() {
        AtmosphereGrid g = grid();
        fill(g, AtmosphereGrid.NONE, 0, 20);
        assertEquals(PrecipKind.NONE, of(g).kindAt(0, 0, 0));
        assertFalse(of(g).thunderAt(0, 0), "unstable air alone is no storm");
        fill(g, AtmosphereGrid.RAIN, 1, 20);
        assertEquals(PrecipKind.NONE, of(g).kindAt(1_000_000, 0, 0), "far from every player");
        assertFalse(of(g).thunderAt(1_000_000, 0));
        assertEquals(PrecipKind.NONE, of().kindAt(0, 0, 0), "no grid at all");
        assertFalse(of().thunderAt(0, 0));
    }

    @Test
    void rainOrSnowFollowsTheTemperatureAtThatHeight() {
        AtmosphereGrid g = grid();
        fill(g, AtmosphereGrid.RAIN, 1, 0);
        Snapshots s = of(g);
        double ground = Math.max(0, g.cHeight[g.cellAt(0, 0)]);
        assertEquals(PrecipKind.RAIN, s.kindAt(0, ground, 0));
        assertEquals(PrecipKind.SNOW, s.kindAt(0, ground + 600, 0), "10 °C at the ground is below -1 °C 600 blocks up");
        assertEquals(PrecipKind.NONE, s.kindAt(0, 2100, 0), "above the clouds");
        fill(g, AtmosphereGrid.SNOW, 1, 0);
        Arrays.fill(g.t, -3);
        assertEquals(PrecipKind.SNOW, of(g).kindAt(0, ground, 0));
        fill(g, AtmosphereGrid.RAIN, 0.01, 0);
        assertEquals(PrecipKind.NONE, of(g).kindAt(0, ground, 0), "below what counts as rain");
    }

    @Test
    void theServerSaysWhatTheClientDraws() {
        AtmosphereGrid g = grid();
        java.util.Random r = new java.util.Random(3);
        for (int k = 0; k < g.n * g.n; k++) {
            g.ptype[k] = (byte) r.nextInt(AtmosphereGrid.PRECIP_NAMES.length);
            g.precip[k] = 0.05f + r.nextFloat();
            g.t[k] = r.nextFloat() * 12 - 5;
        }
        Snapshots s = of(g);
        for (int i = 0; i < 5000; i++) {
            int x = r.nextInt(6000) - 3000, z = r.nextInt(6000) - 3000;
            double y = r.nextInt(300);
            // As WeatherManager.at and SimPrecipRenderer do it for a player standing at (x, y, z).
            int drawn = PrecipKind.at(g.ptype[g.cellAt(x + 0.5, z + 0.5)], (float) SurfaceWeather.tempAt(g, x + 0.5, y, z + 0.5), 0, PrecipKind.column(x, z));
            assertEquals(drawn, s.kindAt(x, y, z), x + "," + y + "," + z);
        }
    }

    @Test
    void thunderNeedsHeavyRainFromUnstableAir() {
        AtmosphereGrid g = grid();
        fill(g, AtmosphereGrid.RAIN, 1, 12);
        assertTrue(of(g).thunderAt(0, 0));
        fill(g, AtmosphereGrid.RAIN, 1, 5);
        assertFalse(of(g).thunderAt(0, 0), "steady rain");
        fill(g, AtmosphereGrid.RAIN, 0.3, 12);
        assertFalse(of(g).thunderAt(0, 0), "light shower");
    }

    @Test
    void hazardsAskForTheStormOverAPlace() {
        AtmosphereGrid g = grid();
        fill(g, AtmosphereGrid.RAIN, 1, 5);
        assertNull(of(g).stormAt(0, 0), "steady rain");
        fill(g, AtmosphereGrid.RAIN, 1, 12);
        assertEquals(new SurfaceWeather.Storm(12, 1, false), of(g).stormAt(0, 0));
        fill(g, AtmosphereGrid.HAIL, 1, 12);
        assertEquals(new SurfaceWeather.Storm(12, 1, true), of(g).stormAt(0, 0));
        assertNull(of(g).stormAt(1_000_000, 0), "far from every player");
        assertNull(of().stormAt(0, 0), "no grid at all");
    }

    // ---- /weather ----

    private static WeatherGrids running(long seed) {
        return running(AtmosphereGridTest.COAST, seed);
    }

    private static WeatherGrids running(ClimateSource src, long seed) {
        WeatherGrids w = new WeatherGrids(src, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, seed);
        for (int i = 0; i < 300; i++) step(w);
        return w;
    }

    private static Snapshots step(WeatherGrids w) {
        w.advance(List.of(new Player("a", 0, 0)), Double.isNaN(w.day()) ? 24.3 : w.day() + STEP, (a, b, c, d) -> true);
        return new Snapshots(w.actives());
    }

    /** Updates (2 s) until the place has (or no longer has) rain or thunder; -1 if not within {@code most}. */
    private static int until(WeatherGrids w, int most, java.util.function.Predicate<Snapshots> p) {
        for (int i = 1; i <= most; i++) if (p.test(step(w))) return i;
        return -1;
    }

    @Test
    void ordersChangeTheWeatherHere() throws java.io.IOException {
        StringBuilder log = new StringBuilder();
        for (long seed = 1; seed <= 2; seed++) {
            WeatherGrids w = running(seed);
            assertTrue(w.order(0, 0, Order.RAIN));
            int rain = until(w, 15, s -> s.kindAt(0, 0, 0) != PrecipKind.NONE);
            int stops = until(w, 600, s -> s.kindAt(0, 0, 0) == PrecipKind.NONE);
            w.order(0, 0, Order.RAIN);
            step(w);
            assertTrue(w.order(0, 0, Order.CLEAR));
            int clear = until(w, 5, s -> s.kindAt(0, 0, 0) == PrecipKind.NONE);
            int back = until(w, 600, s -> s.kindAt(0, 0, 0) != PrecipKind.NONE);
            assertTrue(w.order(0, 0, Order.THUNDER));
            int thunder = until(w, 150, s -> s.thunderAt(0, 0));
            int over = until(w, 600, s -> !s.thunderAt(0, 0));
            // A night's sleep: the clock jumps, and the storm has moved on.
            w.order(0, 0, Order.THUNDER);
            until(w, 150, s -> s.thunderAt(0, 0));
            w.step(w.day() + 0.5);
            boolean morning = new Snapshots(w.actives()).thunderAt(0, 0);
            log.append(String.format("seed %d: rain after %d updates, stops after %d; clear after %d, rain again after %d; thunder after %d, over after %d; thunder after sleeping %s%n",
                    seed, rain, stops, clear, back, thunder, over, morning));
            assertTrue(rain > 0 && (stops < 0 || stops > 30), log.toString());
            assertTrue(clear > 0 && (back < 0 || back > 60), log.toString());
            assertTrue(thunder > 0, log.toString());
            assertFalse(morning, log.toString());
        }
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/weather-orders.txt"), log);
        assertFalse(running(1).order(5_000_000, 0, Order.RAIN), "no weather there");
    }

    /** Cold air is stable by itself: the storm alone got it to ~7 of the 8 it takes (G2.2.5.2). */
    @Test
    void thunderCanBeOrderedInTheCold() throws java.io.IOException {
        StringBuilder log = new StringBuilder();
        boolean ok = true;
        for (float temp : new float[] {-25, -12, -3, 4, 10}) for (long seed = 1; seed <= 2; seed++) {
            WeatherGrids w = running((x, z, o) -> {
                AtmosphereGridTest.COLD.sample(x, z, o);
                o.tempC = temp;
            }, seed);
            assertTrue(w.order(0, 0, Order.THUNDER));
            int thunder = until(w, 15, s -> s.thunderAt(0, 0));
            AtmosphereGrid g = w.actives().get(0);
            int k = g.cellAt(0, 0);
            log.append(String.format("%.0f °C seed %d: thunder after %d (air %.1f, instability %.1f, precip %.2f %s)", temp, seed, thunder,
                    g.t[k], g.instab[k], g.precip[k], AtmosphereGrid.PRECIP_NAMES[g.ptype[k]]));
            int over = until(w, 600, s -> !s.thunderAt(0, 0));
            log.append(String.format(", over after %d%n", over));
            ok &= thunder > 0 && over > 30;
        }
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/weather-orders-cold.txt"), log);
        assertTrue(ok, log.toString());
    }

    @Test
    void aRainCheckIsCheap() throws java.io.IOException {
        AtmosphereGrid[] eight = new AtmosphereGrid[8];
        for (int i = 0; i < 8; i++) {
            eight[i] = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, i * 20_000, 0, 1, 24);
            Arrays.fill(eight[i].cloudTop, 2000);
            fill(eight[i], AtmosphereGrid.RAIN, 1, 12);
        }
        double one = nanos(of(eight[0])), many = nanos(of(eight));
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/rain-check.txt"), String.format("%.0f ns with 1 grid, %.0f ns with 8%n", one, many));
        assertTrue(many < 5000, "ns per check: " + many); // generous: the computer is shared
    }

    @Test
    void aStormCheckIsCheap() throws java.io.IOException {
        AtmosphereGrid g = grid();
        fill(g, AtmosphereGrid.HAIL, 1, 12);
        Snapshots s = of(g);
        double best = 1e9, sum = 0;
        for (int round = 0; round < 5; round++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < 1_000_000; i++) sum += s.stormAt(i % 3000 - 1500, i / 3000 % 3000 - 1500).instability();
            best = Math.min(best, (System.nanoTime() - t0) / 1e6);
        }
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/storm-check.txt"), String.format("%.0f ns%n", best));
        assertTrue(sum > 0 && best < 5000, "ns per check: " + best);
    }

    private static double nanos(Snapshots s) {
        int hits = 0, n = 2_000_000;
        double best = 1e9;
        for (int round = 0; round < 5; round++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < n; i++) if (s.kindAt(i % 3000 - 1500, 20, i / 3000 % 3000 - 1500) == PrecipKind.RAIN) hits++;
            best = Math.min(best, (System.nanoTime() - t0) / (double) n);
        }
        assertTrue(hits > 0);
        return best;
    }
}
