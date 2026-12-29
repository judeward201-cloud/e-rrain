package com.earthterrain.hazard.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.weather.core.WindExposure;
import org.junit.jupiter.api.Test;

class BlizzardRulesTest {
    private static final BlizzardRate N = BlizzardRate.NORMAL;

    @Test
    void itTakesSnowWindAndCold() {
        assertTrue(BlizzardRules.power(20, 0.6, -10, N) > 0.95, "all three");
        assertEquals(0, BlizzardRules.power(30, 0, -20, N), "no snow falling");
        assertEquals(0, BlizzardRules.power(3, 1, -20, N), "quiet snowfall");
        assertEquals(0, BlizzardRules.power(30, 1, 2, N), "too warm");
        for (double x = 0; x < 1; x += 0.1) {
            assertTrue(BlizzardRules.power(10 + 10 * x, 0.3, -5, N) <= BlizzardRules.power(11 + 10 * x, 0.3, -5, N), "more wind");
            assertTrue(BlizzardRules.power(15, x, -5, N) <= BlizzardRules.power(15, x + 0.1, -5, N), "more snow");
            assertTrue(BlizzardRules.power(15, 0.3, -5 * x, N) <= BlizzardRules.power(15, 0.3, -5 * x - 0.5, N), "colder");
        }
    }

    @Test
    void theSettingMovesTheWindItNeeds() {
        assertEquals(0, BlizzardRules.power(40, 2, -30, BlizzardRate.NEVER));
        for (double w = 5; w < 25; w++) {
            double rare = BlizzardRules.power(w, 0.4, -8, BlizzardRate.RARE), normal = BlizzardRules.power(w, 0.4, -8, N), often = BlizzardRules.power(w, 0.4, -8, BlizzardRate.OFTEN);
            assertTrue(rare <= normal && normal <= often, "wind " + w);
        }
    }

    @Test
    void sightIsShortInAnyBlizzard() {
        assertEquals(0, BlizzardRules.mist(0));
        assertTrue(BlizzardRules.mist(0.2) > 0.7);
        assertEquals(1, BlizzardRules.mist(1), 1e-9);
    }

    @Test
    void theSignsGrowAsItComesNearer() {
        BlizzardAhead a = new BlizzardAhead(0.8, 200);
        assertTrue(a.signs(0) > 0 && a.signs(0) < a.signs(100) && a.signs(100) < a.signs(200));
        assertEquals(0.8, a.signs(300), 1e-9);
        assertEquals(0, BlizzardAhead.NONE.signs(0));
    }

    private static double after(double seconds, double power, double exposure, int warm, boolean fire, double from) {
        double c = from;
        for (int i = 0; i < seconds; i++) c = BlizzardRules.chill(c, power, exposure, warm, fire, 1);
        return c;
    }

    @Test
    void theColdComesSlowlyAndShelterFireAndClothesHelp() {
        assertTrue(after(BlizzardRules.FREEZES - 2, 1, 1, 0, false, 0) < 1);
        assertEquals(1, after(BlizzardRules.FREEZES + 1, 1, 1, 0, false, 0), 1e-9);
        assertTrue(after(120, 1, 1, 3, false, 0) < after(120, 1, 1, 1, false, 0), "warm pieces slow it down");
        assertEquals(0, after(600, 1, 1, 4, false, 0), "all four stop it");
        assertEquals(0, after(600, 1, 0.05, 0, false, 0), "out of the wind");
        assertEquals(0, after(600, 1, 1, 0, true, 0), "at a fire");
        assertEquals(0, after(BlizzardRules.WARMS + 1, 1, 0, 0, false, 1), 1e-9, "shelter warms up again");
        assertEquals(0, after(BlizzardRules.WARMS + 1, 0, 1, 0, false, 1), 1e-9, "so does the end of the storm");
    }

    private static int[] wall(int height, int distance) {
        int[] rise = new int[BlizzardRules.LEE];
        rise[distance - 1] = height;
        return rise;
    }

    @Test
    void snowDriftsBehindThings() {
        assertEquals(0, BlizzardRules.drift(new int[BlizzardRules.LEE], 7), "open ground");
        assertEquals(0, BlizzardRules.drift(new int[] {-3, -3, -3, -3, -3, -3, -3, -3}, 7), "a hilltop");
        int before = 8;
        for (int d = 1; d <= BlizzardRules.LEE; d++) {
            int here = BlizzardRules.drift(wall(4, d), 7);
            assertTrue(here <= before && here <= 7 && here >= 0, "shallower farther from the wall");
            before = here;
        }
        assertEquals(7, BlizzardRules.drift(wall(4, 1), 7));
        assertTrue(BlizzardRules.drift(wall(1, 1), 7) < 7 && BlizzardRules.drift(wall(1, 1), 7) > 0, "a small one behind a fence");
        assertEquals(0, BlizzardRules.drift(wall(1, 5), 7), "a low thing has a short lee");
        assertEquals(BlizzardRules.drift(wall(4, 2), 7), BlizzardRules.drift(wall(40, 2), 7), "a cliff is no more than a house");
    }

    /** A closed room from -3 to 3 in x and z, floor at 63, roof at 68. */
    private static WindExposure.Ground room(boolean walls) {
        return new WindExposure.Ground() {
            @Override
            public boolean solid(int x, int y, int z) {
                boolean in = Math.abs(x) <= 3 && Math.abs(z) <= 3;
                return y <= 63 || in && (y == 68 || walls && y < 68 && (Math.abs(x) == 3 || Math.abs(z) == 3));
            }

            @Override
            public int top(int x, int z) {
                return Math.abs(x) <= 3 && Math.abs(z) <= 3 ? 68 : 63;
            }
        };
    }

    /** The whole of the room is warm, the far side of it too; without walls the wind still gets under the roof. */
    @Test
    void nobodyFreezesIndoors() {
        for (double x = -1.5; x <= 2; x += 0.5) assertEquals(0, BlizzardRules.exposure(room(true), x, 65, 0.5, 1, 0), "at " + x);
        assertTrue(BlizzardRules.exposure(room(false), 0.5, 65, 0.5, 1, 0) > 0.3, "a roof alone");
        assertEquals(1, BlizzardRules.exposure(room(true), 20, 65, 0, 1, 0), "out in the open");
    }
}
