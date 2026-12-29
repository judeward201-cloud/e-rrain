package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The weather survives a save and load (G2.2.3). */
class WeatherSaveTest {
    @TempDir Path dir;

    private static WeatherWorld ran() {
        WeatherWorld w = new WeatherWorld(AtmosphereGridTest.COLD, 3000, -5000, 3, 24);
        w.background.lows.add(new AtmosphereGrid.Low(3000, -5000, 15, 6144, false));
        for (int i = 0; i < 40; i++) w.step(w.active.day + 10 / Season.DAY_SECONDS);
        return w;
    }

    private static WeatherWorld read(Path f) throws IOException {
        return WeatherSave.read(f, AtmosphereGridTest.COLD, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, 9);
    }

    @Test
    void comesBackTheSame() throws IOException {
        Path f = dir.resolve("earth_terrain/weather.dat");
        assertNull(WeatherSave.header(f));
        WeatherWorld a = ran();
        WeatherSave.write(f, a, 12.5);
        WeatherSave.write(f, a, 12.5); // replaces an existing file
        assertEquals(12.5, WeatherSave.header(f).dayOffset());
        assertEquals(a.background.originX + 16 * 1024, WeatherSave.header(f).centreX());
        WeatherWorld b = read(f);
        for (AtmosphereGrid[] p : new AtmosphereGrid[][] {{a.active, b.active}, {a.background, b.background}}) {
            assertEquals(p[0].day, p[1].day);
            assertEquals(p[0].originX, p[1].originX);
            assertEquals(p[0].originZ, p[1].originZ);
            assertArrayEquals(p[0].t, p[1].t);
            assertArrayEquals(p[0].snow, p[1].snow);
            assertArrayEquals(p[0].pSnap, p[1].pSnap);
            assertArrayEquals(p[0].ptype, p[1].ptype);
        }
        assertEquals(a.background.lows.size(), b.background.lows.size());
        assertEquals(a.background.lows.get(0).x, b.background.lows.get(0).x);
        assertEquals(a.background.lows.get(0).hu, b.background.lows.get(0).hu);
        // The next step is the same too: nothing that matters was left out (new lows are random, so compare the active grid).
        double next = a.active.day + 2 / Season.DAY_SECONDS;
        a.step(next);
        b.step(next);
        assertArrayEquals(a.active.t, b.active.t, 1e-3f);
        assertArrayEquals(a.active.p, b.active.p, 1e-2f);
    }

    @Test
    void brokenFilesAreRefused() throws IOException {
        Path f = dir.resolve("weather.dat");
        WeatherWorld a = ran();
        a.active.t[5] = Float.NaN;
        WeatherSave.write(f, a, 0);
        assertThrows(IOException.class, () -> read(f));
        byte[] half = java.util.Arrays.copyOf(Files.readAllBytes(f), 5000);
        Files.write(f, half);
        assertThrows(IOException.class, () -> read(f));
        Files.writeString(f, "not a weather file");
        assertThrows(IOException.class, () -> WeatherSave.header(f));
    }

    @Test
    void theSeasonSurvivesABrokenFile() throws IOException {
        Path f = dir.resolve("earth_terrain/weather.dat");
        assertEquals(new WeatherSave.Start(false, 0, null), WeatherSave.start(f), "a new world");
        WeatherSave.write(f, ran(), 12.5);
        assertEquals(new WeatherSave.Start(true, 12.5, null), WeatherSave.start(f), "an old save, without the offset's own file");
        WeatherSave.writeOffset(f, 40.25);
        assertEquals(12.5, WeatherSave.start(f).dayOffset(), "a good weather.dat decides: its grids belong to that day");
        Files.writeString(f, "junk");
        WeatherSave.Start s = WeatherSave.start(f);
        assertEquals(40.25, s.dayOffset());
        assertFalse(s.saved());
        assertNotNull(s.problem());
        Files.delete(f);
        assertEquals(new WeatherSave.Start(false, 40.25, null), WeatherSave.start(f));
        for (String broken : new String[] {"", "junk", "days=4", "days=x\nend\n", "days=NaN\nend\n"}) {
            Files.writeString(WeatherSave.offsetFile(f), broken);
            assertEquals(0, WeatherSave.start(f).dayOffset(), broken);
            assertNotNull(WeatherSave.start(f).problem(), broken);
        }
        WeatherSave.writeOffset(f, -3e-7); // replaces it, and small numbers come back too
        assertEquals(-3e-7, WeatherSave.start(f).dayOffset());
    }

    /** Once the returned future is done, commands may change the weather: the file gets what was there before (G2.2.4). */
    @Test
    void theFileComesFromACopy() throws Exception {
        Path f = dir.resolve("earth_terrain/weather.dat");
        WeatherGrids w = HeldWeatherTest.running(AtmosphereGridTest.COAST, 3, HeldWeatherTest.A);
        float[] q = w.activeAt(0, 0).q.clone();
        int lows = w.backgroundAt(0, 0).lows.size();
        java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.CountDownLatch changed = new java.util.concurrent.CountDownLatch(1);
        java.util.List<IOException> problems = new java.util.concurrent.CopyOnWriteArrayList<>();
        WeatherSave.submit(worker, () -> w, f, 7, problems::add).get();
        java.util.concurrent.Future<?> second = WeatherSave.submit(worker, () -> {
            try { changed.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            return null; // nothing to save: the file stays
        }, f, 8, problems::add);
        w.order(0, 0, WeatherGrids.Order.THUNDER, 1, "a");
        assertFalse(second.isDone(), "still copying: the manager lets no command in");
        changed.countDown();
        worker.shutdown();
        assertTrue(worker.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(problems.isEmpty(), problems.toString());
        assertEquals(7, WeatherSave.header(f).dayOffset());
        WeatherGrids back = new WeatherGrids(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, WeatherSettings.BACKGROUND, 9);
        WeatherSave.read(f, back);
        back.update(java.util.List.of(HeldWeatherTest.A), 0, HeldWeatherTest.YES);
        assertNull(back.heldAt(0, 0));
        assertArrayEquals(q, back.activeAt(0, 0).q);
        assertEquals(lows, back.backgroundAt(0, 0).lows.size());
        Files.delete(f);
        assertEquals(8, WeatherSave.start(f).dayOffset(), "the season is saved also without weather");
    }
}
