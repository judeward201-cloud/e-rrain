package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import com.earthterrain.volcano.core.EruptionClock.Stage;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EruptionClockTest {
    private static final List<Volcano> ALL = volcanoes(777);

    static List<Volcano> volcanoes(long seed) {
        return new WorldNoise(seed, GenSettings.DEFAULT).volcanoes.in(-70000, -70000, 70000, 70000);
    }

    @Test
    void keysAreUniqueAndStable() {
        for (long seed : new long[]{777, 42}) {
            List<Volcano> vs = volcanoes(seed), again = volcanoes(seed);
            Set<Long> keys = new HashSet<>();
            for (Volcano v : vs) assertTrue(keys.add(v.key()), "shared key: " + v);
            assertTrue(vs.size() > 40, "volcanoes: " + vs.size());
            assertEquals(vs, again);
        }
    }

    @Test
    void activityFollowsAge() {
        int[] n = new int[3];
        for (Volcano v : ALL) {
            Activity a = Activity.of(v);
            n[a.ordinal()]++;
            assertEquals(v.flat() || v.age() >= Activity.DIES, a == Activity.DEAD);
            if (a == Activity.ACTIVE) assertTrue(v.age() < Activity.SLEEPS);
        }
        for (Activity a : Activity.values()) assertTrue(n[a.ordinal()] > 0, "none " + a);
    }

    @Test
    void deadOnesNeverErupt() {
        EruptionClock clock = new EruptionClock(777);
        for (Volcano v : ALL) if (Activity.of(v) == Activity.DEAD) {
            assertNull(clock.next(v, 5));
            for (int d = 0; d < 3000; d += 7) assertEquals(Stage.QUIET, clock.stage(v, d));
        }
    }

    /** Stages come in order with one to three days of warning, after the last eruption is cold, so none overlap. */
    @Test
    void stagesInOrder() {
        for (EruptionClock clock : List.of(new EruptionClock(777), new EruptionClock(777, EruptionClock.SHORTEST, EruptionClock.SHORTEST)))
            for (Volcano v : ALL) if (Activity.of(v) != Activity.DEAD) {
                double before = 0;
                for (long n = 0; n < 40; n++) {
                    Eruption e = clock.eruption(v, n);
                    assertTrue(before < e.smoke() && e.smoke() < e.rumbling() && e.rumbling() < e.start() && e.start() < e.end() && e.end() < e.cold(), before + " " + e);
                    before = e.cold();
                    double warn = e.start() - e.smoke();
                    assertTrue(warn >= 1 - 1e-9 && warn <= 3 + 1e-9);
                    assertTrue(e.lava() >= (v.shield() ? 60_000 : 15_000) && e.lava() <= (v.shield() ? 300_000 : 70_000));
                    assertEquals(Stage.QUIET, clock.stage(v, e.smoke() - 1e-6));
                    assertEquals(Stage.SMOKE, clock.stage(v, e.smoke() + 1e-6));
                    assertEquals(Stage.RUMBLING, clock.stage(v, e.rumbling() + 1e-6));
                    assertEquals(Stage.ERUPTION, clock.stage(v, e.start() + 1e-6));
                    assertEquals(Stage.COOLING, clock.stage(v, e.end() + 1e-6));
                    assertEquals(e, clock.next(v, e.start()));
                    assertEquals(n + 1, clock.next(v, e.cold()).number());
                    assertEquals(0, e.out(e.start()));
                    assertEquals(e.lava(), e.out(e.end()));
                    assertTrue(e.out((e.start() + e.end()) / 2) > e.lava() / 2);
                }
            }
    }

    @Test
    void howOften() {
        EruptionClock clock = new EruptionClock(new WorldNoise(777, GenSettings.DEFAULT), EruptionClock.ROUND_LO, EruptionClock.ROUND_HI, null);
        Set<Integer> lengths = new HashSet<>();
        for (Volcano v : ALL) {
            if (Activity.of(v) == Activity.DEAD) continue;
            double days = (clock.eruption(v, 100).start() - clock.eruption(v, 0).start()) / 100;
            double k = Activity.of(v) == Activity.SLEEPING ? EruptionClock.SLEEP : 1;
            assertTrue(days > 58 * k && days < 124 * k, days + " days for " + v);
            assertEquals(clock.round(v), days, 0.05 * days, "its own supply");
            for (long n = 1; n < 5; n++) lengths.add((int) ((clock.eruption(v, n).start() - clock.eruption(v, n - 1).start()) / k));
        }
        assertTrue(lengths.size() > 20, "some years bring more magma than others");
    }

    @Test
    void moreMagmaMoreOften() {
        EruptionClock clock = new EruptionClock(777);
        Volcano v = ALL.stream().filter(o -> Activity.of(o) == Activity.ACTIVE).findFirst().orElseThrow(), old = aged(v, 0.34), young = aged(v, 0.01);
        assertTrue(clock.round(young) < clock.round(old) - 10);
        // It fills up, and once it has begun to smoke it is as good as full.
        Eruption e = clock.eruption(v, 3);
        double before = 0;
        for (double day = clock.eruption(v, 2).end() + 0.01; day < e.start(); day += 0.5) {
            assertTrue(clock.full(v, day) >= before, "sinks at " + day);
            assertTrue(clock.unrest(v, day + 0.5) >= clock.unrest(v, day) + 0.499);
            before = clock.full(v, day);
        }
        assertTrue(before > 0.97 && clock.full(v, e.end()) < 0.2 && clock.full(v, e.smoke() - 20) < 0.96);
    }

    private static Volcano aged(Volcano v, double age) {
        return new Volcano(v.x(), v.z(), v.shield(), v.source(), v.sea(), v.base(), v.height(), v.radius(), v.crater(), v.depth(), age, v.cut(), v.id(), v.key());
    }

    /** A strong quake sets off a volcano that is nearly full, with its warning, and less lava; not one that is half empty. Nobody knows before. */
    @Test
    void quakesOpenTheWay() {
        WorldNoise wn = new WorldNoise(777, GenSettings.DEFAULT);
        EruptionClock plain = new EruptionClock(wn, 60, 120, null);
        Volcano v = ALL.stream().filter(o -> Activity.of(o) == Activity.ACTIVE).findFirst().orElseThrow();
        Eruption was = plain.eruption(v, 2), last = plain.eruption(v, 1);
        double near = was.smoke() - 4, half = (last.end() + was.smoke()) / 2;
        for (boolean ready : new boolean[] {true, false}) {
            double quake = ready ? near : half;
            EruptionClock.Opens opens = (o, from, to) -> quake > from && quake <= to ? quake : Double.NaN;
            EruptionClock a = new EruptionClock(wn, 60, 120, opens), b = new EruptionClock(wn, 60, 120, opens);
            b.current(v, 5000); // asked for later days first
            assertEquals(was, a.current(v, quake - 0.1));
            assertEquals(was, b.current(v, quake - 0.1));
            Eruption now = a.current(v, quake + 0.1);
            assertEquals(now, b.current(v, quake + 0.1));
            if (ready) assertTrue(now.smoke() == quake && now.start() >= quake + 1 && now.lava() <= was.lava() && now.seed() == was.seed(), now + " was " + was);
            else assertEquals(was, now);
            assertEquals(a.eruption(v, 6), b.eruption(v, 6));
        }
    }

    @Test
    void onlySeedAndVolcanoDecide() {
        EruptionClock a = new EruptionClock(777), b = new EruptionClock(777), other = new EruptionClock(778);
        Set<Double> starts = new HashSet<>();
        for (Volcano v : ALL) if (Activity.of(v) != Activity.DEAD) {
            Eruption late = a.eruption(v, 9);
            assertEquals(b.eruption(v, 3), a.eruption(v, 3));
            assertEquals(late, b.eruption(v, 9));
            assertNotEquals(late.start(), other.eruption(v, 9).start());
            assertTrue(starts.add(late.start()), "two volcanoes in step");
        }
        assertThrows(IllegalArgumentException.class, () -> new EruptionClock(1, 5, 5));
    }
}
