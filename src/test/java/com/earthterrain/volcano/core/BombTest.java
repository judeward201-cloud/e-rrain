package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.BombStrike.Kind;
import com.earthterrain.volcano.core.BombStrike.Put;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BombTest {
    private static final List<Volcano> ALL = EruptionClockTest.volcanoes(777);

    private static Volcano one(boolean shield) {
        return ALL.stream().filter(v -> v.shield() == shield && !v.sea() && Activity.of(v) == Activity.ACTIVE).findFirst().orElseThrow();
    }

    @Test
    void comesDownWhereItWasAimed() {
        for (double[] t : new double[][]{{300, 100, 0}, {-900, -300, 400}, {50, 90, 20}, {0.2, 0, 0}, {120, 260, -60}}) {
            Bomb b = Bomb.at(1, 0, 0, 200, 0, t[0], t[1], t[2], 1.0, 1);
            assertTrue(b.vy() > 0);
            double best = 1e9;
            for (double s = 0; s < Bomb.LASTS; s += 0.01) if (b.vy() - Bomb.G * s < 0) best = Math.min(best, Math.hypot(Math.hypot(b.x(s) - t[0], b.z(s) - t[2]), b.y(s) - t[1]));
            assertTrue(best < 1.5, "misses by " + best);
        }
    }

    @Test
    void mostNearAFewFarOutOfTheCrater() {
        Volcano v = one(false);
        double y = 63 + v.base() + v.profile(0);
        List<Double> far = new ArrayList<>();
        for (Bomb b : Bomb.salvo(v, y, 4, 2000, 1, 0, 100)) {
            double t = 0.2;
            while (b.y(t) > Bomb.ground(v, Math.hypot(b.x(t) - v.x(), b.z(t) - v.z())) || b.vy() > Bomb.G * t && t < 1) t += 0.02;
            assertTrue(t < Bomb.LASTS && t > 3, "flies " + t + " s");
            assertTrue(b.size() >= Bomb.SMALLEST && b.size() <= Bomb.BIGGEST);
            far.add(Math.hypot(b.x(t) - v.x(), b.z(t) - v.z()));
        }
        far.sort(null);
        assertTrue(far.get(20) > v.crater() * 0.7, "out of the crater: " + far.get(20) + " of " + v.crater());
        assertTrue(far.get(1000) < v.radius() * 0.5, "half within " + far.get(1000) + " of " + v.radius());
        assertTrue(far.get(1900) > v.radius() * 0.8 && far.get(1999) < 1500, far.get(1900) + ", " + far.get(1999));
    }

    @Test
    void salvosComeWithHardBurstsAndSeldomFromShields() {
        int[] salvos = {0, 0}, bombs = {0, 0};
        for (int s = 0; s < 2; s++) for (long t = 0; t < 240_000; t++) {
            int n = Bomb.due(one(s == 1).key(), t, s == 1, 1);
            if (n == 0) continue;
            salvos[s]++;
            bombs[s] += n;
            assertTrue(n <= 9);
        }
        // Ten days: one about every 15 to 30 seconds from a steep one.
        assertTrue(salvos[0] > 400 && salvos[0] < 900, "salvos " + salvos[0]);
        assertTrue(bombs[1] > 0 && bombs[1] * 10 < bombs[0]);
        int weak = 0;
        for (long t = 0; t < 240_000; t++) {
            assertEquals(0, Bomb.due(one(false).key(), t, false, 0));
            weak += Bomb.due(one(false).key(), t, false, 0.4);
        }
        assertTrue(weak < bombs[0] / 4, "a weak eruption throws few: " + weak + " of " + bombs[0]);
    }

    @Test
    void harmFallsOffWithDistance() {
        Bomb b = Bomb.at(1, 0, 0, 0, 0, 9, 0, 9, 1, 1);
        assertEquals(20, b.harm(0.5));
        assertTrue(b.harm(3) < 20 && b.harm(3) > b.harm(5));
        assertEquals(0, b.harm(b.reach()));
    }

    /** Flat ground up to y = 0 with grass on it. */
    private static final class Land implements BombStrike.Blocks {
        final Map<List<Integer>, Kind> set = new HashMap<>();
        final Map<List<Integer>, Put> put = new HashMap<>();

        @Override
        public Kind kind(int x, int y, int z) {
            return set.getOrDefault(List.of(x, y, z), y <= 0 ? Kind.SOLID : y == 1 ? Kind.SOFT : Kind.AIR);
        }

        @Override
        public void put(int x, int y, int z, Put what) {
            assertTrue(kind(x, y, z) != Kind.SPARED && kind(x, y, z) != Kind.WATER && kind(x, y, z) != Kind.HARD);
            put.put(List.of(x, y, z), what);
            set.put(List.of(x, y, z), what == Put.NOTHING ? Kind.AIR : what == Put.FIRE ? Kind.SOFT : Kind.SOLID);
        }

        long count(Put p) {
            return put.values().stream().filter(o -> o == p).count();
        }
    }

    private static Land strike(Land l, double size, boolean fires, int budget) {
        BombStrike s = new BombStrike(l, 0, 0, 0, size, 3, fires);
        while (!s.done()) assertTrue(s.lay(l, budget) <= budget);
        return l;
    }

    @Test
    void leavesAPitRocksAndFires() {
        for (double size : new double[]{0.5, 1, 1.9}) {
            Land l = strike(new Land(), size, true, 1000);
            assertTrue(l.count(Put.HOT) >= 1 && l.count(Put.ROCK) >= 2 && l.count(Put.FIRE) >= 1, l.put.values().toString());
            long gone = l.set.entrySet().stream().filter(e -> e.getKey().get(1) <= 0 && e.getValue() == Kind.AIR).count();
            assertTrue(gone >= 3 && gone < 150, gone + " blocks gone, size " + size);
            for (var e : l.put.entrySet()) {
                if (e.getValue() == Put.NOTHING) continue;
                List<Integer> p = e.getKey();
                assertNotEquals(Kind.AIR, l.kind(p.get(0), p.get(1) - 1, p.get(2)), "nothing hangs in the air");
            }
            assertEquals(0, strike(new Land(), size, false, 1000).count(Put.FIRE));
        }
    }

    @Test
    void theBudgetChangesNothing() {
        assertEquals(strike(new Land(), 1.6, true, 1000).put, strike(new Land(), 1.6, true, 3).put);
    }

    @Test
    void sparesBuildsAndWater() {
        for (int far = 0; far < 7; far++) {
            Land l = new Land();
            l.set.put(List.of(far, 1, 0), Kind.SPARED);
            assertTrue(strike(l, 1.9, true, 1000).put.isEmpty(), "a build " + far + " blocks away");
        }
        Land l = new Land();
        l.set.put(List.of(3, 0, 0), Kind.WATER);
        assertEquals(0, strike(l, 1, true, 1000).count(Put.NOTHING), "no pit beside water");
        l = new Land();
        l.set.put(List.of(0, 0, 0), Kind.WATER);
        assertTrue(strike(l, 1, true, 1000).put.isEmpty());
    }

    @Test
    void aBuildSetDownMeanwhileStays() {
        Land l = new Land();
        BombStrike s = new BombStrike(l, 0, 0, 0, 1.5, 3, true);
        s.lay(l, 2);
        for (int x = -9; x < 10; x++) for (int z = -9; z < 10; z++) l.set.put(List.of(x, 0, z), Kind.SPARED);
        while (!s.done()) s.lay(l, 5); // Land.put refuses builds
    }

    @Test
    void trailFollowsTheBomb() {
        Bomb b = Bomb.at(1, 0, 0, 200, 0, 300, 100, 0, 1, 1);
        Plume.Puff p = new Plume.Puff();
        assertEquals(0, BombPuffs.end(-1, 9));
        for (double t = 0.2; t < 14; t += 0.3) {
            int n = BombPuffs.end(t, 9) - 1;
            if (n < BombPuffs.first(t)) continue;
            BombPuffs.trail(b, n, t, p);
            double at = Math.min(t, 9);
            assertTrue(Math.hypot(p.x - b.x(at), p.y - b.y(at)) < 16);
            assertTrue(p.alpha >= 0 && p.alpha <= 1);
        }
        double gone = 9 + BombPuffs.LIFE + 0.2;
        assertTrue(BombPuffs.end(gone, 9) <= BombPuffs.first(gone), "gone in the end");
    }
}
