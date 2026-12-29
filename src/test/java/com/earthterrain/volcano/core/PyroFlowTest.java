package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.WorldNoise;
import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PyroFlowTest {
    private static final List<Volcano> ALL = EruptionClockTest.volcanoes(777);
    private static final Volcano STEEP = ALL.stream().filter(PyroFlow::can).filter(v -> Activity.of(v) == Activity.ACTIVE).findFirst().orElseThrow();

    /** The fresh cone with a valley 60 deep and about 100 wide down its south side. */
    private static float cone(int i, int j) {
        return cone(i, j, 60);
    }

    /** Share of the parcels within 120 blocks of the valley's middle, on the lower flank. */
    private static double inValley(PyroFlow f) {
        double in = 0, all = 0;
        for (long k : f.chunks().keySet()) for (int n = 0; n < 16; n++) {
            double dx = (((int) k << 2) + n % 4) * 4 + 2 - STEEP.x(), dz = (((int) (k >> 32) << 2) + n / 4) * 4 + 2 - STEEP.z(), r = Math.hypot(dx, dz);
            if (r < STEEP.radius() * 0.6 || r > STEEP.radius() * 0.8) continue;
            all += f.chunks().get(k).parcels[n];
            if (dz > 0 && Math.abs(dx) < 120) in += f.chunks().get(k).parcels[n];
        }
        return in / all;
    }

    private static float cone(int i, int j, double deep) {
        double dx = i * 4 + 2 - STEEP.x(), dz = j * 4 + 2 - STEEP.z(), r = Math.max(Math.hypot(dx, dz), STEEP.crater());
        double valley = dz < 0 ? 0 : deep * Math.exp(-dx * dx / 2500) * Math.min(1, dz / 300) + 0.004 * Math.max(0, dz);
        return (float) (63 + Math.max(0, STEEP.base() + STEEP.profile(Math.min(r, STEEP.radius()))) - valley);
    }

    private static PyroFlow run(PyroFlow.Land land, int budget) {
        PyroFlow f = new PyroFlow(STEEP, 5, land);
        while (f.step(budget)) { }
        return f;
    }

    /** For the mudflows' tests. */
    static PyroFlow example() {
        return run(PyroFlowTest::cone, Integer.MAX_VALUE);
    }

    private static void same(PyroFlow a, PyroFlow b) {
        assertEquals(a.over(), b.over());
        assertEquals(a.chunks().keySet(), b.chunks().keySet());
        for (long k : a.chunks().keySet()) {
            PyroFlow.Chunk c = a.chunks().get(k), d = b.chunks().get(k);
            assertArrayEquals(c.from, d.from);
            assertArrayEquals(c.to, d.to);
            assertArrayEquals(c.speed, d.speed);
            assertArrayEquals(c.parcels, d.parcels);
            assertArrayEquals(c.ground, d.ground);
        }
        assertEquals(a.tracks().size(), b.tracks().size());
        for (int k = 0; k < a.tracks().size(); k++) assertArrayEquals(a.tracks().get(k).at(), b.tracks().get(k).at());
    }

    @Test
    void theBudgetChangesNothing() {
        PyroFlow a = run(PyroFlowTest::cone, Integer.MAX_VALUE);
        assertTrue(a.done());
        same(a, run(PyroFlowTest::cone, 777));
    }

    @Test
    void waitsForLandAndEndsTheSame() {
        Set<Long> known = new HashSet<>(), asked = new HashSet<>();
        PyroFlow f = new PyroFlow(STEEP, 5, (i, j) -> {
            long k = PyroFlow.key(i >> 5, j >> 5);
            if (known.contains(k)) return cone(i, j);
            asked.add(k);
            return Float.NaN;
        });
        int waits = 0;
        while (!f.done()) {
            assertFalse(f.step(Integer.MAX_VALUE));
            if (f.done()) break;
            assertTrue(f.waiting());
            assertFalse(asked.isEmpty());
            known.addAll(asked);
            asked.clear();
            assertTrue(++waits < 1000);
        }
        assertTrue(waits > 3);
        same(run(PyroFlowTest::cone, Integer.MAX_VALUE), f);
    }

    @Test
    void racesDownTheValleyAndStops() {
        PyroFlow f = run(PyroFlowTest::cone, Integer.MAX_VALUE);
        double valley = inValley(f), chance = inValley(run((i, j) -> cone(i, j, 0), Integer.MAX_VALUE));
        assertTrue(valley > 0.5 && valley > 2 * chance, valley + " in the valley, without one " + chance);
        double farthest = 0;
        int fastest = 0;
        for (long k : f.chunks().keySet()) {
            PyroFlow.Chunk c = f.chunks().get(k);
            for (int n = 0; n < 16; n++) {
                if (c.from[n] < 0) continue;
                double dx = (((int) k << 2) + n % 4) * 4 + 2 - STEEP.x(), dz = (((int) (k >> 32) << 2) + n / 4) * 4 + 2 - STEEP.z(), r = Math.hypot(dx, dz);
                assertTrue(c.to[n] >= c.from[n] && c.ash(n) >= 1 && c.ash(n) <= 4 && c.high(n) < 60);
                farthest = Math.max(farthest, r);
                fastest = Math.max(fastest, c.speed[n]);
            }
        }
        assertTrue(farthest > STEEP.radius() * 0.6 && farthest < STEEP.radius() * 2.5, "reaches " + farthest);
        assertTrue(fastest > 12 && fastest < 60, "fastest " + fastest); // a sprinting player makes 5.6
        assertTrue(f.over() < 250 * PyroFlow.PER_SECOND);
        assertEquals(PyroFlow.PARCELS / PyroFlow.DRAWN, f.tracks().size());
    }

    @Test
    void onlyTheMostViolentEruptionsOfSteepOnes() {
        EruptionClock clock = new EruptionClock(new WorldNoise(777, GenSettings.DEFAULT), 60, 120, null);
        int n = 0, with = 0, twice = 0, mixed = 0;
        for (Volcano v : ALL) {
            int here = 0;
            for (int k = 0; k < 60; k++) {
                Eruption e = clock.eruption(v, k);
                if (e == null) continue;
                double day = PyroFlow.due(v, e, 0), again = PyroFlow.due(v, e, 1);
                if (!PyroFlow.can(v)) {
                    assertTrue(Double.isNaN(day) && Double.isNaN(again));
                    continue;
                }
                n++;
                if (Double.isNaN(day)) { assertTrue(Double.isNaN(again)); continue; }
                here++;
                assertEquals(EruptionClock.Stage.ERUPTION, e.stage(day));
                if (Double.isNaN(again)) continue;
                twice++;
                assertTrue(again > day + 0.05 && e.stage(again) == EruptionClock.Stage.ERUPTION && PyroFlow.seed(e, 1) != PyroFlow.seed(e, 0));
            }
            with += here;
            if (here > 0 && here < 60) mixed++;
        }
        assertTrue(with > 0.2 * n && with < 0.45 * n && twice < 0.1 * n && mixed > 3, with + " of " + n + ", twice " + twice + ", volcanoes that do and do not " + mixed);
        // More pressure, more flows: the same eruption after a longer quiet time.
        Volcano v = ALL.stream().filter(o -> PyroFlow.can(o) && Activity.of(o) != Activity.DEAD).findFirst().orElseThrow();
        Eruption e = clock.eruption(v, 1);
        assertTrue(PyroFlow.violence(v, new Eruption(1, e.smoke() - 0.1, e.rumbling(), e.start(), e.end(), e.cold(), e.lava(), 5)) > PyroFlow.violence(v, e));
        assertEquals(PyroFlow.violence(v, e), PyroFlow.violence(v, new Eruption(1, e.smoke(), e.rumbling(), e.start(), e.end(), e.cold(), e.lava(), 99)), "no dice");
    }
}
