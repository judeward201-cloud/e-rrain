package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Warnings that follow from the pressure, and those that come to nothing. */
class RestlessTest {
    private static final EruptionClock CLOCK = new EruptionClock(777);
    private static final Eruptions ALL = new Eruptions(CLOCK, java.util.Map.of());
    private static final List<Volcano> ACTIVE = EruptionClockTest.volcanoes(777).stream().filter(v -> Activity.of(v) == Activity.ACTIVE).toList();

    @Test
    void warningsComeInTheirRealOrder() {
        Set<Long> leads = new HashSet<>();
        for (Volcano v : ACTIVE) {
            Eruption e = CLOCK.eruption(v, 2);
            double quakes = 0, steam = 0, blasts = 0, sinks = 0, trees = 0, ash = 0;
            // Backwards from the outbreak, each until it is not there.
            for (double day = e.start() - 1e-6; day > e.start() - 12; day -= 0.01) {
                Signs s = ALL.signs(v, day);
                if (quakes == 0 && s.rumble() <= 0) quakes = day;
                if (steam == 0 && s.smoke() <= 0) steam = day;
                if (blasts == 0 && s.restless() < Restless.BLASTS) blasts = day;
                if (sinks == 0 && Restless.sunk(s.restless()) == 0) sinks = day;
                if (trees == 0 && Restless.dead(s.restless()) <= 0) trees = day;
                if (ash == 0 && s.dark() <= 0.05) ash = day;
            }
            assertTrue(quakes > 0 && quakes < steam && steam < blasts && blasts <= sinks && sinks < trees && trees < ash && ash < e.start(),
                    quakes + " " + steam + " " + blasts + " " + sinks + " " + trees + " " + ash + " " + e);
            leads.add(Math.round((e.start() - quakes) * 4));
        }
        assertTrue(leads.size() >= 4, "volcanoes differ: " + leads);
    }

    @Test
    void someCalmDownAgain() {
        int alarms = 0, eruptions = 0, steep = 0, shields = 0;
        double days = 0, restless = 0;
        for (Volcano v : ACTIVE) {
            long first = CLOCK.current(v, 100).number(), last = CLOCK.current(v, 1100).number();
            eruptions += (int) (last - first);
            double crest = 0, before = 0;
            for (double day = 100; day < 1100; day += 0.05) {
                Eruption e = CLOCK.current(v, day);
                double r = day < e.smoke() ? CLOCK.push(v, day) : 0;
                assertTrue(r >= 0 && r <= 0.8, "never ash from a false alarm: " + r);
                if (day < e.smoke()) assertTrue(before == 0 || Math.abs(r - before) < 0.08, "no jump at " + day + ": " + before + " -> " + r);
                before = day < e.smoke() ? r : 0;
                days++;
                if (r > 0) restless++;
                crest = Math.max(crest, r);
                if (r <= 0) {
                    // Over without an eruption: a false alarm if it got as far as steam.
                    if (day < e.smoke() && crest >= Restless.STEAMS) {
                        alarms++;
                        if (v.shield()) shields++; else steep++;
                    }
                    crest = 0;
                }
            }
        }
        System.out.printf("%d volcanoes, 1000 days: %d eruptions, %d false alarms with steam (%d steep, %d shields), restless %.0f%% of the days%n", ACTIVE.size(), eruptions, alarms, steep, shields,
                100 * restless / days);
        assertTrue(alarms > 0.2 * eruptions && alarms < 1.6 * eruptions, alarms + " false alarms, " + eruptions + " eruptions");
        assertTrue(restless < 0.4 * days, "calm most of the time: " + restless / days);
    }

    @Test
    void aPushIsTheSameWhoeverAsks() {
        Volcano v = ACTIVE.get(0);
        EruptionClock other = new EruptionClock(777);
        double late = other.push(v, 700);
        for (double day = 0; day <= 700; day += 3.7) assertEquals(CLOCK.push(v, day), new EruptionClock(777).push(v, day), 1e-12);
        assertEquals(CLOCK.push(v, 700), late, 1e-12);
    }

    @Test
    void theLakeTurnsGreyThenGreenAndSinks() {
        int blue = 0x3F76E4;
        assertEquals(blue, Restless.water(blue, 0.3));
        int grey = Restless.water(blue, 0.52), green = Restless.water(blue, 0.8);
        assertTrue(Math.abs((grey >> 16 & 255) - (grey & 255)) < 25, Integer.toHexString(grey));
        assertTrue((green >> 8 & 255) > (green & 255) + 20 && (green >> 8 & 255) > (green >> 16 & 255) + 40, Integer.toHexString(green));
        int before = 0;
        for (double r = 0; r <= 1; r += 0.01) {
            assertTrue(Restless.sunk(r) - before >= 0 && Restless.sunk(r) - before <= 1);
            before = Restless.sunk(r);
        }
        assertEquals(Restless.SINKS, before);
    }

    /** A round lake with a stream that runs out over steps of one block. */
    private static CraterLake.Water lake(int stepEvery) {
        return new CraterLake.Water() {
            @Override
            public int top(int x, int z) {
                if (Math.hypot(x, z) < 50) return 100;
                return x > 0 && Math.abs(z) < 3 && x < 400 ? 100 - (x - 45) / stepEvery : Integer.MIN_VALUE;
            }

            @Override
            public int depth(int x, int z) {
                return Math.hypot(x, z) < 45 ? 20 : 1;
            }
        };
    }

    @Test
    void theLakeSinksAsOneWithoutWallsOfWater() {
        CraterLake.Water w = lake(8);
        CraterLake l = CraterLake.of(0, 0, 80, w);
        assertEquals(100, l.top);
        assertEquals(3, l.most);
        for (int sunk = 1; sunk <= l.most; sunk++) for (int z = -60; z <= 60; z++) for (int x = -60; x <= 120; x++) {
            int t = w.top(x, z);
            if (t == Integer.MIN_VALUE) {
                assertFalse(l.has(x, z));
                continue;
            }
            // Whatever stands higher than the lake then is part of it.
            if (t > l.top - sunk) assertTrue(l.has(x, z), x + " " + z);
        }
        int c = l.columns.get(PyroFlow.key(0, 0))[0];
        assertTrue(l.wet(c, 100) && l.wet(c, 98) && !l.wet(c, 97) && !l.wet(c, 101));
        int stream = l.columns.get(PyroFlow.key(3, 0))[10]; // x 58: one step down, one deep
        assertTrue(l.wet(stream, 99) && !l.wet(stream, 100) && !l.wet(stream, 98));
        // Where the stream stays level for long, the lake sinks less, or not at all.
        assertEquals(1, CraterLake.of(0, 0, 80, lake(60)).most);
        assertSame(CraterLake.NONE, CraterLake.of(0, 0, 80, lake(1000)));
        assertSame(CraterLake.NONE, CraterLake.of(3000, 0, 80, w));
    }

    @Test
    void treesDieInHollowsFromTheMiddle() {
        Volcano v = ACTIVE.stream().filter(o -> !o.shield()).findFirst().orElseThrow();
        int hx = (int) v.x() + (int) (1.7 * v.crater()), hz = (int) v.z();
        // An even cone with one hollow in it.
        List<BadAir.Patch> all = BadAir.of(v, (x, z) -> (int) Math.round(500 - 0.4 * Math.hypot(x - v.x(), z - v.z()) - 9 * Math.exp(-(Math.pow(x - hx, 2) + Math.pow(z - hz, 2)) / 500)));
        assertFalse(all.isEmpty());
        for (BadAir.Patch p : all) assertTrue(Math.hypot(p.x() - hx, p.z() - hz) < 40, p + " is no hollow");
        BadAir.Patch p = new BadAir.Patch(0, 0, 15);
        int before = 0;
        for (double share = 0; share <= 1; share += 0.125) {
            int n = 0;
            for (int z = -20; z <= 20; z++) for (int x = -20; x <= 20; x++) if (BadAir.dead(p, x, 80, z, share)) n++;
            assertTrue(n >= before);
            before = n;
            if (share == 0) assertEquals(0, n);
        }
        assertTrue(before > 0.95 * Math.PI * 225, "all of it in the end");
        assertEquals(0, Restless.dead(0.59));
        assertEquals(1, Restless.dead(0.95), 1e-9);
    }
}
