package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class MudFlowTest {
    /** Land that falls to the east with a valley along z = 0 that bends, water from x = {@code sea} on. */
    private record Valley(double slope, int sea) implements MudFlow.Land {
        @Override
        public float height(int i, int j) {
            double mid = 12 * Math.sin(i / 25.0);
            return i >= sea ? 63 : (float) Math.floor(Math.max(63, 63 + (sea - i) * 4 * slope + Math.min(40, 0.35 * Math.abs(j - mid) * 4)));
        }

        @Override
        public boolean wet(int i, int j) {
            return i >= sea;
        }
    }

    private static MudFlow.Ash ash(double much, MudFlow.Source... from) {
        return new MudFlow.Ash(List.of(from), much, 0.35, 1000, new long[0]);
    }

    private static MudFlow run(MudFlow.Land land, double volume) {
        return MudFlow.of(ash(1000, new MudFlow.Source(0, 0, 1000)), volume, land);
    }

    private static double left(MudFlow f) {
        double sum = 0;
        for (MudFlow.Chunk c : f.chunks().values()) for (int n = 0; n < 16; n++) if (c.from[n] >= 0) sum += 16 * c.leaves[n];
        return sum;
    }

    @Test
    void runsDownTheValleyAndNotOverItsSides() {
        Valley v = new Valley(0.08, 1000);
        MudFlow f = run(v, 8000);
        assertTrue(f.length() > 500, "" + f.length());
        for (long k : f.chunks().keySet()) for (int n = 0; n < 16; n++) {
            MudFlow.Chunk c = f.chunks().get(k);
            if (c.from[n] < 0) continue;
            int i = ((int) k << 2) + n % 4, j = ((int) (k >> 32) << 2) + n / 4;
            assertTrue(Math.abs(j - 12 * Math.sin(i / 25.0)) < 9, i + " " + j);
            assertTrue(c.top[n] > v.height(i, j), "mud under the ground");
            assertTrue(c.top[n] - v.height(i, j) < 9, "deep " + (c.top[n] - v.height(i, j)));
            assertTrue(c.speed[n] >= 3 && c.speed[n] <= 11);
        }
    }

    @Test
    void leavesNoMoreThanThereWasAndMoreRunsFarther() {
        Valley v = new Valley(0.06, 3000);
        double last = 0;
        for (double much : new double[]{1000, 4000, 16000}) {
            MudFlow f = run(v, much);
            assertTrue(left(f) <= much * 1.1 && left(f) > much * 0.5, much + " leaves " + left(f));
            assertTrue(f.length() > last);
            last = f.length();
        }
    }

    @Test
    void wideWaterTakesItIn() {
        MudFlow f = run(new Valley(0.1, 100), 200_000);
        for (long k : f.chunks().keySet()) assertTrue((int) k <= 28, "chunk " + (int) k);
        assertTrue(f.length() > 380);
    }

    @Test
    void outOfAHollowItRunsOverTheLowestRim() {
        MudFlow.Land hollow = new MudFlow.Land() {
            @Override
            public float height(int i, int j) {
                return i > 10 && i < 16 && Math.abs(j) < 4 ? 90 : i < 60 ? 100 - i / 10 + Math.abs(j) : 80 + Math.abs(j);
            }

            @Override
            public boolean wet(int i, int j) {
                return false;
            }
        };
        assertTrue(run(hollow, 5000).length() > 150);
    }

    @Test
    void smallOnesJoinLargerOnes() {
        Valley v = new Valley(0.08, 1000);
        MudFlow one = run(v, 4000), two = MudFlow.of(ash(2000, new MudFlow.Source(0, 0, 1000), new MudFlow.Source(3, 40, 1000)), 8000, v);
        assertTrue(two.length() > one.length() * 1.3, one.length() + " " + two.length());
    }

    @Test
    void waitsForLandAndEndsTheSame() {
        Valley v = new Valley(0.08, 1000);
        int[] known = {4};
        MudFlow.Land slow = new MudFlow.Land() {
            @Override
            public float height(int i, int j) {
                return i > known[0] ? Float.NaN : v.height(i, j);
            }

            @Override
            public boolean wet(int i, int j) {
                return v.wet(i, j);
            }
        };
        assertNull(run(slow, 6000));
        known[0] = 5000;
        MudFlow a = run(v, 6000), b = run(slow, 6000);
        assertEquals(a.places(), b.places());
        assertEquals(a.chunks().keySet(), b.chunks().keySet());
    }

    @Test
    void firstDeepThenOnlyWhatItLeaves() {
        MudFlow f = run(new Valley(0.05, 1000), 8000);
        MudFlow.Chunk c = f.chunks().values().iterator().next();
        int n = 0;
        while (c.from[n] < 0) n++;
        int ground = c.top[n] - 3;
        assertEquals(ground, c.height(n, ground, c.from[n] - 1));
        assertEquals(c.top[n], c.height(n, ground, c.from[n]));
        int was = c.top[n];
        for (int t = c.from[n]; t < c.from[n] + c.lasts[n] + 5; t++) {
            assertTrue(c.height(n, ground, t) <= was);
            was = c.height(n, ground, t);
        }
        assertEquals(ground + c.leaves[n], was);
    }

    @Test
    void moreWaterMoreMudAndEachTakesAQuarter() {
        MudFlow.Ash a = ash(8000);
        double needs = MudFlow.needs(a, 1);
        assertEquals(10, needs, 0.01);
        assertTrue(MudFlow.volume(a, 0, 20, needs) > MudFlow.volume(a, 0, 10, needs));
        assertEquals(0.75, MudFlow.volume(a, 1, 10, needs) / MudFlow.volume(a, 0, 10, needs), 1e-9);
        assertTrue(MudFlow.needs(new MudFlow.Ash(List.of(), 1, 0.45, 1, new long[0]), 1) < needs);
    }

    @Test
    void theAshOfAFlowGathersInItsValley() {
        PyroFlow p = PyroFlowTest.example();
        MudFlow.Ash a = MudFlow.ash(p);
        assertTrue(a.ash() > 0 && a.steep() >= MudFlow.STEEP);
        double sum = a.sources().stream().mapToDouble(MudFlow.Source::ash).sum();
        assertTrue(sum > 0.3 * a.ash() && sum <= a.ash() * 1.0001, sum + " of " + a.ash());
        assertEquals(a.sources(), MudFlow.ash(PyroFlowTest.example()).sources());
    }
}
