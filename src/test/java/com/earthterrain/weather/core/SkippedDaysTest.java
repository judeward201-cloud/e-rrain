package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Skipped days lay the snow that would have fallen and melt what would have melted; snow changes in the whole view (G2.2.2.10). */
class SkippedDaysTest {
    private static ClimateSource land(double tempC) {
        return (x, z, o) -> {
            o.water = false; o.height = 100; o.tempC = (float) tempC; o.rain = 1; o.sun = 0.5f;
            o.windU = 0.6f; o.windV = 0; o.forest = 0;
        };
    }

    private static SurfaceWeather.Snapshots now(WeatherWorld w) {
        return new SurfaceWeather.Snapshots(List.of(w.active));
    }

    private static SurfaceWeather.Skipped skipped(double gone, double fresh) {
        return new SurfaceWeather.Skipped(gone, fresh);
    }

    @Test
    void aColumnLosesWhatMeltedAndGetsWhatFell() {
        assertEquals(3, GroundSnow.afterSkip(3, skipped(0, 0), 0, 1, 3), "nothing happened");
        assertEquals(0, GroundSnow.afterSkip(3, skipped(5, 0), 0.5, 1, 3), "a warm spell");
        assertEquals(2, GroundSnow.afterSkip(0, skipped(5, 2), 0.5, 1, 3), "melted, then snowed again");
        assertEquals(3, GroundSnow.afterSkip(3, skipped(0, 1), 0.5, 1, 3), "a little new snow on deep old snow");
        assertEquals(3, GroundSnow.afterSkip(0, skipped(0, 8), 0.5, 1, 3), "never above the most layers");
        assertEquals(0, GroundSnow.afterSkip(0, skipped(0, 8), 0.5, 0, 3), "cliffs stay bare");
        assertTrue(GroundSnow.afterSkip(2, skipped(1.4, 0), 0.05, 1, 3) < GroundSnow.afterSkip(2, skipped(1.4, 0), 0.95, 1, 3), "sunny ground first");
    }

    @Test
    void meltAndSnowfallFollowTheColumnsOwnTemperature() {
        SkippedDays s = new SkippedDays(10, 2, new float[] {30, 30, 30, 30});
        for (int k = 0; k < 4; k++) {
            s.add(k, 5, 0.5, 12, 1000); // rain at 5 °C, snow 10 °C colder up
            s.add(k, 5, 0, 20, 0);
        }
        assertEquals(1000 * 20 / 4000.0 * 5 / 8, s.at(0, 0.5, 0.5, 0).gone(), 1e-3, "same pace as the live melt");
        assertEquals(0, s.at(0, 0.5, 0.5, 0).fresh(), 1e-6);
        assertEquals(0, s.at(0, 0.5, 0.5, -10).gone(), 1e-6, "a summit below 1 °C loses nothing");
        assertEquals(0.8 + 0.5 * 2 * 20 / 10, s.at(0, 0.5, 0.5, -10).fresh(), 1e-3);
        assertEquals(12, s.least(0, 0.5, 0.5), 1e-3);
    }

    @Test
    void aSkippedWinterLaysSnowAndASkippedSummerMeltsIt() {
        WeatherWorld w = new WeatherWorld(land(2), 0, 0, 5, Season.middle("winter", 96) + 56);
        w.step(w.active.day + 0.01);
        assertEquals(0, now(w).lastSkip(), "an ordinary step is no jump");
        w.step(Season.middle("winter", 96) + 96);
        SurfaceWeather.Snapshots winter = now(w);
        long id = winter.lastSkip();
        assertTrue(id != 0);
        SurfaceWeather.Skipped s = winter.skippedAt(0, 100, 0, 0);
        System.out.println("into winter: " + s + ", 600 up " + winter.skippedAt(0, 700, 0, 0) + ", now " + winter.at(0, 100, 0));
        assertTrue(GroundSnow.afterSkip(0, winter.skippedAt(0, 700, 0, 0), 0.5, 1, 3) >= 1, "snow on the heights");
        w.step(w.active.day + 0.01);
        assertEquals(id, now(w).lastSkip(), "still the same jump");
        w.step(Season.middle("summer", 96) + (Season.middle("summer", 96) > Season.middle("winter", 96) ? 96 : 192));
        SurfaceWeather.Snapshots summer = now(w);
        System.out.println("into summer: " + summer.skippedAt(0, 100, 0, 0) + ", 1200 up " + summer.skippedAt(0, 1300, 0, 0));
        assertTrue(summer.lastSkip() != id);
        assertEquals(0, GroundSnow.afterSkip(7, summer.skippedAt(0, 100, 0, 0), 0.99, 1, 3), "gone in the valley");
        assertTrue(GroundSnow.afterSkip(3, summer.skippedAt(0, 1300, 0, 0), 0, 1, 3) >= 3, "kept on a summit that stays cold");
        assertEquals(0, summer.leastSnowCm(0, 0), 1e-3, "snow a player took away in winter counts as melted by now");
    }

    @Test
    void takenSnowStaysGoneUnlessNewSnowFell() {
        ClearedColumns c = new ClearedColumns();
        c.clear(3, 0, 20);
        // Dry frost for days: nothing falls, the pack stays.
        SkippedDays dry = new SkippedDays(10, 2, new float[] {20, 20, 20, 20});
        for (int k = 0; k < 4; k++) dry.add(k, -8, 0, 20, 5000);
        assertEquals(0, GroundSnow.afterSkip(0, dry.at(0, 0, 0, 0), 0.5, 1, 3));
        c.settle(k -> dry.least(0, 0, 0));
        assertEquals(20, c.oldCm(3), 0.1);
        assertEquals(0, GroundSnow.layers(GroundSnow.depthAgain(-8, 20, 0, 0, 1, false, 3, c.oldCm(3), c.left(3))));
        // It thaws and snows again: the pack is as deep as before, but all of it is new.
        SkippedDays thaw = new SkippedDays(20, 2, new float[] {20, 20, 20, 20});
        for (int k = 0; k < 4; k++) { thaw.add(k, 6, 0, 0, 5000); thaw.add(k, -5, 0.5, 20, 1000); }
        assertTrue(GroundSnow.afterSkip(0, thaw.at(0, 0, 0, 0), 0.5, 1, 3) >= 2);
        c.settle(k -> thaw.least(0, 0, 0));
        assertTrue(c.isEmpty());
    }

    @Test
    void movesAlongWithTheGrid() {
        WeatherWorld w = new WeatherWorld(land(2), 0, 0, 5, 80);
        w.step(82);
        SurfaceWeather.Skipped before = now(w).skippedAt(300, 700, 300, 0);
        w.active.shift(5, -3);
        SurfaceWeather.Skipped after = now(w).skippedAt(300, 700, 300, 0);
        assertEquals(before.gone(), after.gone(), 1e-4);
        assertEquals(before.fresh(), after.fresh(), 1e-4);
        assertNull(now(w).skippedAt(1e6, 0, 0, 0));
    }

    /** No straight edge: the whole view is visited, near and far alike, soon enough for one melt round (4,000 ticks). */
    @Test
    void everyChunkInViewIsVisited() {
        for (int view = 2; view <= 32; view++) {
            double ticks = Math.pow(2 * view + 1, 2) / GroundSnow.visits(view);
            assertTrue(ticks < 1100, view + ": " + ticks);
            if (view <= 12) assertTrue(ticks <= 160, "as fast as before at " + view + ": " + ticks);
        }
    }
}
