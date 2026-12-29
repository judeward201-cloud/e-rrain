package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.WeatherGrids.Player;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** /tc weather wind, and the weather without a player (G2.6.5). */
class FixedWindTest {
    private static final Player A = HeldWeatherTest.A;

    private static void assertWind(WeatherGrids w, double u, double v) {
        SurfaceWeather.Snapshots s = new SurfaceWeather.Snapshots(w.actives());
        for (double y : new double[] {64, 1200, 2000}) {
            assertEquals(u, s.windAt(500, y, -900).u(), 1e-3);
            assertEquals(v, s.windAt(500, y, -900).v(), 1e-3);
        }
        Instruments.Reading r = Instruments.Reading.of(w.activeAt(500, -900), 500, 70, -900);
        assertEquals(Math.hypot(u, v), r.windMs(), 1e-3);
    }

    @Test
    void theWindIsAsAskedAndTheWeatherGoesOnBelow(@TempDir Path dir) throws IOException {
        WeatherGrids w = HeldWeatherTest.running(AtmosphereGridTest.COAST, 3, A), plain = HeldWeatherTest.running(AtmosphereGridTest.COAST, 3, A);
        w.fixWind(12, 90);
        assertWind(w, 12, 0); // at once
        Player walked = new Player("a", 3000, 0);
        for (int i = 0; i < 60; i++) {
            Player p = i < 30 ? A : walked; // the grid moves on the way
            HeldWeatherTest.step(w, false, p);
            HeldWeatherTest.step(plain, false, p);
            assertWind(w, 12, 0);
        }
        w.fixWind(5, 180);
        assertWind(w, 0, 5); // south is +z
        HeldWeatherTest.step(w, true, walked); // also while the weather stands still
        HeldWeatherTest.step(plain, true, walked);
        assertWind(w, 0, 5);
        assertArrayEquals(plain.activeAt(0, 0).t, w.activeAt(0, 0).t);
        assertArrayEquals(plain.activeAt(0, 0).cloud, w.activeAt(0, 0).cloud);

        WeatherSave.write(dir.resolve("a/weather.dat"), w, 0);
        assertWind(w, 0, 5);
        WeatherGrids back = new WeatherGrids(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, 9);
        WeatherSave.read(dir.resolve("a/weather.dat"), back);
        back.update(List.of(walked), 0, HeldWeatherTest.YES);
        assertArrayEquals(plain.activeAt(0, 0).u, back.activeAt(0, 0).u, "the file holds the real wind");

        assertTrue(w.letWindGo());
        assertFalse(w.letWindGo());
        assertArrayEquals(plain.activeAt(0, 0).u, w.activeAt(0, 0).u);
        assertArrayEquals(plain.activeAt(0, 0).vUp, w.activeAt(0, 0).vUp);
    }

    @Test
    void aWatchedPlaceStandsInForAPlayer() {
        WatchedPlace p = new WatchedPlace();
        assertTrue(p.where(List.of()).isEmpty());
        p.ask(100, 200);
        WeatherGrids w = new WeatherGrids(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, 1);
        for (int i = 0; i < 5; i++) w.advance(p.where(List.of()), 24 + i * HeldWeatherTest.STEP, HeldWeatherTest.YES);
        assertEquals(1, w.actives().size());
        assertTrue(w.activeAt(100, 200) != null && w.stepped());
        List<Player> was = p.where(List.of());
        p.ask(1500, 200);
        assertEquals(was, p.where(List.of()), "near enough");
        p.ask(9000, 200);
        assertEquals(9000, p.where(List.of()).get(0).x());
        List<Player> real = List.of(A);
        assertSame(real, p.where(real));
        assertTrue(p.where(List.of()).isEmpty(), "a real player ends it");
    }
}
