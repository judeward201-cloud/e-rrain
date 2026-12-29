package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Wind on ships (G2.6.2): exposure decides the push, parked or flying. Wind blows toward +x in every case. */
class ShipWindTest {
    /** Flat ground at y 63 plus boxes {x0, y0, z0, x1, y1, z1} (inclusive). */
    private static WindExposure.Ground world(int[]... boxes) {
        return new WindExposure.Ground() {
            @Override public boolean solid(int x, int y, int z) {
                if (y <= 63) return true;
                for (int[] b : boxes) if (x >= b[0] && x <= b[3] && y >= b[1] && y <= b[4] && z >= b[2] && z <= b[5]) return true;
                return false;
            }
            @Override public int top(int x, int z) {
                int t = 63;
                for (int[] b : boxes) if (x >= b[0] && x <= b[3] && z >= b[2] && z <= b[5]) t = Math.max(t, b[4]);
                return t;
            }
        };
    }

    private static double at(WindExposure.Ground g) {
        return WindExposure.at(g, 0.5, 66.5, 0.5, 1, 0);
    }

    private static final int[] ROOF = {-12, 80, -12, 12, 80, 12}, UPWIND_WALL = {-12, 64, -12, -12, 80, 12}, LEE_WALL = {12, 64, -12, 12, 80, 12};

    @Test
    void openGroundTakesTheFullWind() {
        assertEquals(1, at(world()));
        assertEquals(1, at(world(LEE_WALL)), "a wall downwind shelters nothing");
    }

    @Test
    void hangarsShelter() {
        double wall = at(world(UPWIND_WALL)), openSide = at(world(ROOF, LEE_WALL)), closed = at(world(ROOF, UPWIND_WALL, LEE_WALL));
        assertTrue(wall < 0.6, "behind a wall: " + wall);
        assertEquals(0.5, openSide, 1e-9, "the wind blows into a hangar's open side");
        assertTrue(closed < 0.3, "closed hangar: " + closed);
        assertEquals(0, at(world(new int[] {-2, 64, -2, -1, 70, 2})), 1e-9, "right behind a wall");
    }

    @Test
    void hillsShelterTheirLee() {
        double lee = at(world(new int[] {-100, 64, -50, -60, 110, 50})), low = at(world(new int[] {-100, 64, -50, -60, 67, 50}));
        assertTrue(lee < 0.3, "lee of a hill: " + lee);
        assertTrue(low > 0.9, "a bank hardly matters: " + low);
        assertEquals(1, at(world(new int[] {60, 64, -50, 100, 110, 50})), "a hill downwind");
    }

    @Test
    void pushGrowsWithWindAndNeverOvershoots() {
        double dt = 0.05 / 8;
        double breeze = WindForce.impulse(4, 50, 150, 1, 1, dt) / dt / 150, storm = WindForce.impulse(26, 50, 150, 1, 1, dt) / dt / 150;
        assertTrue(breeze < 1, "a breeze stays under the parked limit: " + breeze);
        assertTrue(storm > 5, "a storm pushes hard: " + storm);
        assertEquals(0.1 * 20, WindForce.impulse(20, 1e6, 1, 1, 1, 1), 1e-9, "a huge light sail gains at most a tenth of the difference");
        assertEquals(0, WindForce.impulse(26, 50, 150, 0, 1, dt));
        // Left alone, a ship drifts up to the wind's speed and never past it.
        double v = 0;
        for (int i = 0; i < 200_000; i++) v += WindForce.impulse(15 - v, 50, 150, 1, 1, dt) / 150;
        assertTrue(v > 10 && v <= 15, "drift " + v);
    }

    @Test
    void gustsAverageOut() {
        double sum = 0, max = 0;
        for (int i = 0; i < 20_000; i++) { double g = WindForce.gust(i * 0.05, 1, 1); sum += g; max = Math.max(max, g); }
        assertEquals(1, sum / 20_000, 0.01);
        assertTrue(max > 1.2 && max <= 1.4, "strongest gust " + max);
    }

    @Test
    void snapshotWindMatchesTheGrid() {
        AtmosphereGrid g = new AtmosphereGrid(AtmosphereGridTest.COAST, WeatherSettings.DEFAULT, 0, 0, 1, 24);
        for (int i = 0; i < 50; i++) g.step(g.day + 2 / Season.DAY_SECONDS);
        SurfaceWeather.Snapshot s = new SurfaceWeather.Snapshot(g);
        for (double y : new double[] {70, 1200, 1800}) {
            float[] w = g.windAt(300, y, -700);
            assertEquals(10 * w[0], s.windAt(300, y, -700).u(), 1e-3);
            assertEquals(10 * w[1], s.windAt(300, y, -700).v(), 1e-3);
        }
    }
}
