package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.WeatherGrids.Order;
import com.earthterrain.weather.core.WeatherGrids.Player;
import java.util.ArrayDeque;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The station's forecast (G2.4.2). */
class ForecastTest {
    private static final Player A = HeldWeatherTest.A;

    private static WeatherGrids weather(long seed) {
        return HeldWeatherTest.running(AtmosphereGridTest.COAST, seed, A);
    }

    private static Forecast run(WeatherGrids w, long seed) {
        return Forecast.run(w.copyAt(0, 0, seed), 0, 70, 0, Forecast.DAYS, Forecast.RUNS, seed, () -> false);
    }

    @Test
    void aCopyGoesOnLikeTheWeatherAndLeavesItAlone() {
        WeatherGrids w = weather(3);
        w.fixWind(20, 90); // the copy takes the real wind
        WeatherGrids copy = w.copyAt(0, 0, 1);
        w.letWindGo();
        float[] t = w.activeAt(0, 0).t.clone(), u = w.activeAt(0, 0).u.clone(), bt = w.backgroundAt(0, 0).t.clone();
        assertArrayEquals(u, copy.activeAt(0, 0).u);
        assertNotNull(run(w, 5));
        assertArrayEquals(t, w.activeAt(0, 0).t);
        assertArrayEquals(u, w.activeAt(0, 0).u);
        assertArrayEquals(bt, w.backgroundAt(0, 0).t);
        double to = w.day() + HeldWeatherTest.STEP;
        w.step(to);
        copy.step(to);
        assertArrayEquals(w.activeAt(0, 0).t, copy.activeAt(0, 0).t, 1e-3f);
        assertArrayEquals(w.activeAt(0, 0).cloud, copy.activeAt(0, 0).cloud, 1e-3f);
        assertNull(w.copyAt(90_000, 0, 1), "no weather there");
    }

    /** The further ahead, the more the runs part and the less sure the forecast says it is. */
    @Test
    @org.junit.jupiter.api.Tag("slow")
    void itGetsLessCertainFurtherAhead() {
        double[] sure = lessCertain(6);
        assertTrue(sure[0] > sure[1] && sure[1] > sure[2]);
    }

    /** The quick part of the test above: two seeds are too few for how sure it is on average (G5.4.26). */
    @Test
    void theRunsPart() {
        lessCertain(2);
    }

    /** Checks the forecasts of some seeds; how sure they are per day, on average. */
    private static double[] lessCertain(int seeds) {
        double[] sure = new double[3], spread = new double[3];
        for (int s = 0; s < seeds; s++) {
            Forecast f = run(weather(10 + s), 100 + s);
            assertEquals(Forecast.DAYS, f.days().size());
            for (int d = 0; d < 3; d++) {
                Forecast.Day x = f.days().get(d);
                sure[d] += x.sure() / seeds;
                spread[d] += x.spread() / seeds;
                assertTrue(x.sure() >= 0 && x.sure() <= Forecast.SUREST[d] && x.low() <= x.high(), x.toString());
                if (d > 0) assertTrue(x.sure() <= f.days().get(d - 1).sure());
            }
            System.out.println("FORECAST " + String.join(" | ", f.lines()));
        }
        System.out.printf("FORECAST sure %.2f %.2f %.2f, spread %.2f %.2f %.2f %n", sure[0], sure[1], sure[2], spread[0], spread[1], spread[2]);
        assertTrue(spread[2] > spread[0], "the runs part");
        return sure;
    }

    /**
     * Against the weather that then comes, stepped every 2 s as in the game: prints how far off the chance of rain was per day
     * (mean squared error; always saying 50% gives 0.25) and whether the runs' longer steps rain more or less than the game.
     */
    @Test
    @org.junit.jupiter.api.Tag("slow")
    void itIsCloseToWhatThenHappens() {
        int cases = 24;
        double[] error = new double[3], said = new double[3], came = new double[3], warm = new double[3];
        java.util.stream.IntStream.range(0, cases).forEach(c -> {
            WeatherGrids w = weather(200 + c);
            Forecast f = run(w, 900 + c);
            for (int d = 0; d < 3; d++) {
                boolean wet = false;
                double high = -99;
                for (int i = 0; i < 600; i++) {
                    HeldWeatherTest.step(w, false, A);
                    if (i % 30 != 29) continue; // looked at as often as the runs are
                    Instruments.Reading r = Instruments.Reading.of(w.activeAt(0, 0), 0, 70, 0);
                    wet |= r.precip() > 0.02 && r.ptype() != AtmosphereGrid.NONE;
                    high = Math.max(high, r.tempC());
                }
                double p = f.days().get(d).wet(), is = wet ? 1 : 0;
                error[d] += (p - is) * (p - is) / cases;
                said[d] += p / cases;
                came[d] += is / cases;
                warm[d] += Math.abs(f.days().get(d).high() - high) / cases;
            }
        });
        for (int d = 0; d < 3; d++) System.out.printf("SKILL day %d: error %.3f, rain said %.2f came %.2f, high off by %.1f degrees%n", d + 1, error[d], said[d], came[d], warm[d]);
        assertTrue(warm[0] < 3, "first day's high");
        assertEquals((came[0] + came[1] + came[2]) / 3, (said[0] + said[1] + said[2]) / 3, 0.15, "as much rain as comes (G2.4.2.2)");
    }

    /** Weather held by /weather comes along into the runs. */
    @Test
    void heldWeatherIsForeseen() {
        WeatherGrids w = weather(4);
        w.order(0, 0, Order.RAIN, 1, null);
        w.step(w.day() + HeldWeatherTest.STEP);
        assertEquals(1, run(w, 1).days().get(0).wet());
        w.order(0, 0, Order.CLEAR, 1, null);
        w.step(w.day() + HeldWeatherTest.STEP);
        assertEquals(0, run(w, 1).days().get(0).wet());
    }

    @Test
    void theCallerNeverWaitsAndOldForecastsGo() {
        WeatherGrids w = weather(5);
        ArrayDeque<Runnable> later = new ArrayDeque<>();
        Forecaster f = new Forecaster(later::add);
        assertNull(f.get(w, 0, 70, 0, 0));
        assertNull(f.get(w, 0, 70, 0, 0));
        assertEquals(1, later.size(), "one at a time");
        later.poll().run();
        Forecast a = f.get(w, 0, 70, 0, 0);
        assertNotNull(a);
        assertSame(a, f.get(w, 100, 70, 100, 0), "the same cell");
        assertEquals(0, later.size(), "still fresh");
        w.step(w.day() + Forecaster.REFRESH_DAYS * 1.01);
        assertSame(a, f.get(w, 0, 70, 0, 0), "shown until the new one is there");
        assertEquals(1, later.size());
        later.poll().run();
        Forecast b = f.get(w, 0, 70, 0, 0);
        assertTrue(b.madeAt() > a.madeAt());
        assertNull(f.get(w, 0, 70, 0, 1), "/weather changed everything");
        later.poll().run();
        assertNotNull(f.get(w, 0, 70, 0, 1));
        w.step(w.day() + 0.5);
        assertNull(f.get(w, 0, 70, 0, 1), "slept through");
        f.stop();
        later.poll().run();
        assertNull(f.get(w, 0, 70, 0, 1));
        assertTrue(later.isEmpty());
    }

    @Test
    void theTextFitsTheScreen() {
        Forecast f = new Forecast(0, List.of(new Forecast.Day(-12.4, 3, 2.2, 14, 0.8, 1, AtmosphereGrid.FREEZING_RAIN, 0.3, 0, 0.95),
                new Forecast.Day(5, 9, 0.2, 4, 0.1, 0, AtmosphereGrid.NONE, 0, 0, 0.5), new Forecast.Day(5, 9, 1, 4, 0.5, 0.2, AtmosphereGrid.SNOW, 0, 0.4, 0.2)));
        List<String> l = f.lines();
        assertEquals(3 * Forecast.LINES, l.size());
        assertEquals("Next 24 h: quite sure (95%)", l.get(0));
        assertEquals("Freezing rain likely (100%), thunder 30%", l.get(2));
        assertEquals("24-48 h: fairly sure (50%)", l.get(3));
        assertEquals("Dry and clear", l.get(5));
        assertEquals("Small chance of snow (20%), blizzard 40%", l.get(8));
        for (String s : l) assertTrue(s.length() < 60, s);
    }

    /** Prints the cost; only a wide limit is asserted, as computers differ. */
    @Test
    @org.junit.jupiter.api.Tag("slow")
    void cost() {
        WeatherGrids w = weather(6);
        run(w, 0);
        long t0 = System.nanoTime();
        for (int i = 0; i < 200; i++) w.copyAt(0, 0, i);
        long t1 = System.nanoTime();
        for (int i = 0; i < 2; i++) run(w, i);
        long t2 = System.nanoTime();
        for (int i = 0; i < 300; i++) HeldWeatherTest.step(w, false, A);
        long t3 = System.nanoTime();
        System.out.printf("COST forecast: copy %.3f ms, %d runs of %d days %.0f ms, a normal step %.2f ms%n", (t1 - t0) / 2e8, Forecast.RUNS, Forecast.DAYS,
                (t2 - t1) / 2e6, (t3 - t2) / 3e8);
        assertTrue((t1 - t0) / 2e8 < 5, "copying is all the server's thread does");
    }
}
