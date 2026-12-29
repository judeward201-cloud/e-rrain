package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import org.junit.jupiter.api.Test;

class VentsTest {
    /** A round cone with a crater, its rim lower toward the east. */
    private static Ground cone(Volcano v, boolean loaded) {
        return new Ground() {
            public Kind kind(int x, int z) { return loaded || x < v.x() ? Kind.OPEN : Kind.UNKNOWN; }
            public int height(int x, int z) {
                double dx = x - v.x(), r = Math.hypot(dx, z - v.z());
                double h = r < v.crater() ? 260 - 0.4 * (v.crater() - r) : 260 - 0.35 * (r - v.crater());
                return (int) (h - 15 * dx / Math.max(1, r) * Math.min(1, r / v.crater()));
            }
        };
    }

    @Test
    void overTheLowestRimOrFromTheFlank() {
        EruptionClock clock = new EruptionClock(777);
        int rim = 0, flank = 0;
        for (Volcano v : EruptionClockTest.volcanoes(777)) {
            if (Activity.of(v) == Activity.DEAD) continue;
            for (int n = 0; n < 10; n++) {
                Eruption e = clock.eruption(v, n);
                Ground g = cone(v, true);
                int[] p = Vents.find(v, e, g);
                assertNotNull(p);
                double r = Math.hypot(p[0] - v.x(), p[1] - v.z());
                assertTrue(r > v.crater() * 0.9 && r < v.radius(), "distance " + r + " of " + v);
                assertArrayEquals(p, Vents.find(v, new Eruption(n, e.smoke(), e.rumbling(), e.start(), e.end(), e.cold(), e.lava(), 99), g), "no dice");
                if (Vents.over(v, e) > 0) {
                    flank++;
                    assertTrue(r > v.crater() * 1.2 && p[0] - v.x() > 0.9 * r, "east, where the least rock lies over it");
                    continue;
                }
                rim++;
                assertTrue(p[0] - v.x() > 0.9 * r, "east, where the rim is lowest");
                // Lava from there runs away from the crater.
                LavaFlow f = new LavaFlow(g, p[0], p[1], 3000, v.shield(), e.seed());
                while (!f.ended()) f.step(1000, Integer.MAX_VALUE, 0, (x, y, z) -> assertTrue(Math.hypot(x - v.x(), z - v.z()) > v.crater() * 0.8, "back in the crater"));
            }
        }
        assertTrue(rim > 20 && flank > 20, rim + " over the rim, " + flank + " from the flank");
    }

    /** A stream out of the crater on the low side, as from a crater lake: the lava comes out somewhere dry. */
    @Test
    void notIntoTheStreamOfACraterLake() {
        EruptionClock clock = new EruptionClock(777);
        for (Volcano v : EruptionClockTest.volcanoes(777)) {
            if (Activity.of(v) == Activity.DEAD) continue;
            Ground g = cone(v, true), stream = new Ground() {
                public Kind kind(int x, int z) { return x > v.x() && Math.abs(z - v.z()) < 3 ? Kind.WATER : Kind.OPEN; }
                public int height(int x, int z) { return g.height(x, z); }
            };
            for (int n = 0; n < 5; n++) {
                int[] p = Vents.find(v, clock.eruption(v, n), stream);
                assertTrue(p[0] < v.x() || Math.abs(p[1] - v.z()) > Vents.DRY - 3, "beside the stream: " + p[0] + "," + p[1] + " of " + v);
            }
        }
    }

    @Test
    void waitsForTheLand() {
        EruptionClock clock = new EruptionClock(777);
        Volcano v = EruptionClockTest.volcanoes(777).stream().filter(w -> Activity.of(w) == Activity.ACTIVE).findFirst().orElseThrow();
        for (int n = 0; n < 10; n++) {
            int[] p = Vents.find(v, clock.eruption(v, n), cone(v, false));
            assertTrue(p == null || p[0] < v.x());
        }
    }
}
