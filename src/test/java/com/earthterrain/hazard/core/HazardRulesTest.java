package com.earthterrain.hazard.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

class HazardRulesTest {
    // ---- warnings ----

    @Test
    void aPlayerIsWarnedOncePerEvent() {
        Alarms<String> a = new Alarms<>();
        int told = 0;
        for (long t = 0; t <= 20_000; t += 40) if (a.danger("a", Hazard.HAIL, t)) told++;
        assertEquals(1, told, "one long storm");
        assertFalse(a.danger("a", Hazard.HAIL, 20_000 + Alarms.REST), "back within the quiet time: the same storm");
        assertTrue(a.danger("a", Hazard.HAIL, 20_001 + 2 * Alarms.REST), "a new storm");
        assertTrue(a.danger("a", Hazard.LIGHTNING, 20_000), "each hazard by itself");
        assertTrue(a.danger("b", Hazard.HAIL, 20_002 + 2 * Alarms.REST), "each player by themselves");
        assertTrue(a.danger("a", Hazard.HAIL, 5), "the clock was set back");
    }

    // ---- lightning ----

    private static int[] ground(int height) {
        int[] top = new int[65 * 65];
        Arrays.fill(top, height);
        return top;
    }

    private static double share(int[] top, int k) {
        Random r = new Random(1);
        int hits = 0;
        for (int i = 0; i < 4000; i++) if (Exposed.pick(top, r::nextDouble) == k) hits++;
        return hits / 4000.0;
    }

    @Test
    void towersAreHitFirstAndFlatGroundEvenly() {
        int[] top = ground(70);
        assertTrue(share(top, 2000) < 0.01);
        top[2000] = 90;
        double tower = share(top, 2000);
        assertTrue(tower > 0.5 && tower < 0.9, "tower of 20 on flat ground: " + tower);
        top[2000] = 50;
        assertTrue(share(top, 2000) < 0.01, "a pit");
    }

    @Test
    void summitsAreHitMoreThanSlopes() {
        int[] top = new int[65 * 65];
        for (int k = 0; k < top.length; k++) top[k] = 200 - (int) Math.hypot(k % 65 - 32, k / 65 - 32); // a cone, 45 degrees
        Random r = new Random(2);
        double sum = 0, mean = Arrays.stream(top).average().orElseThrow();
        for (int i = 0; i < 4000; i++) sum += top[Exposed.pick(top, r::nextDouble)];
        assertTrue(sum / 4000 > mean + 8, "mean height of strikes " + sum / 4000 + ", of the ground " + mean);
    }

    @Test
    void groundThatIsNotLoadedIsNeverHit() {
        int[] top = ground(Exposed.UNKNOWN);
        assertEquals(-1, Exposed.pick(top, () -> 0.5));
        top[7] = 60;
        assertEquals(7, Exposed.pick(top, () -> 0));
        assertEquals(7, Exposed.pick(top, () -> 0.9999999));
    }

    @Test
    void strongStormsStrikeMoreButNeverInQuickSuccession() {
        assertEquals(Strikes.LEAST, Strikes.rate(0));
        assertEquals(Strikes.MOST, Strikes.rate(1));
        Strikes s = new Strikes();
        assertTrue(s.allow(0, 0, 100));
        assertFalse(s.allow(300, 0, 100 + Strikes.GAP - 1), "the sky would flash twice within 3 s");
        assertTrue(s.allow(5000, 0, 101), "another player's storm");
        assertTrue(s.allow(300, 0, 100 + Strikes.GAP));
        assertTrue(s.allow(0, 0, 5), "the clock was set back");
        assertEquals(4, s.count());
    }

    @Test
    void strengthGrowsWithTheStorm() {
        assertEquals(0, StormPower.lightning(8, 2));
        assertTrue(StormPower.lightning(9, 0.8) < StormPower.lightning(11, 0.8) && StormPower.lightning(9, 0.8) < StormPower.lightning(9, 1));
        assertEquals(0, StormPower.hail(StormPower.HAIL_LANDS, 2), "melts on the way down");
        assertTrue(StormPower.hail(9.01, 0.6) >= 0.1, "hail that falls is never nothing");
        for (double in = 0; in < 60; in += 5) for (double pr = 0; pr <= 2; pr += 0.5) {
            assertTrue(StormPower.lightning(in, pr) >= 0 && StormPower.lightning(in, pr) <= 1);
            assertTrue(StormPower.hail(in, pr) <= 1);
        }
    }

    // ---- hail ----

    @Test
    void hailHurtsButNeverKills() {
        for (double power : new double[] {0.1, 0.5, 1}) for (float max : new float[] {4, 10, 20}) {
            float health = max;
            for (int i = 0; i < 100; i++) health -= HailRules.damage(power, health, max);
            assertTrue(health >= max / 2 && health < max, health + " of " + max + " at " + power);
        }
        assertEquals(0, HailRules.hurtChance(0));
    }

    @Test
    void cropsGoBackAFewStages() {
        for (double roll = 0; roll < 1; roll += 0.01) {
            int weak = HailRules.age(7, 0.1, roll), strong = HailRules.age(7, 1, roll);
            assertTrue(weak <= 6 && weak >= 5 && strong <= 6 && strong >= 4, weak + " " + strong);
            assertEquals(0, HailRules.age(0, 1, roll));
        }
    }

    @Test
    void onlyLargeHailBreaksGlass() {
        assertFalse(HailRules.breaksGlass(HailRules.LARGE - 0.01, 0));
        assertTrue(HailRules.breaksGlass(1, 0));
        assertFalse(HailRules.breaksGlass(1, 0.9));
    }

    /** What hail of 2 minutes, a long one, does to a field: enough to notice, not a lost harvest. */
    @Test
    void aStormHitsAPartOfAField() {
        double columns = Math.PI * HailRules.RADIUS * HailRules.RADIUS, inCircle = Math.PI / 4;
        double weak = 2400 * HailRules.hits(0.1) * inCircle / columns, strong = 2400 * HailRules.hits(1) * inCircle / columns;
        assertTrue(weak > 0.1 && weak < 0.3, "hits per plant, weak: " + weak);
        assertTrue(strong > 0.5 && strong < 0.8, "hits per plant, strongest: " + strong);
        assertTrue(strong * HailRules.LEAF < 0.05, "leaves lost: " + strong * HailRules.LEAF);
        assertEquals(0, HailRules.hits(0));
    }

    // ---- cost ----

    @Test
    void pickingAPlaceIsCheap() throws java.io.IOException {
        int[] top = ground(70);
        Random r = new Random(3);
        double best = 1e9;
        for (int round = 0; round < 20; round++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < 100; i++) Exposed.pick(top, r::nextDouble);
            best = Math.min(best, (System.nanoTime() - t0) / 100e3);
        }
        java.nio.file.Files.createDirectories(java.nio.file.Path.of("build"));
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/strike-pick.txt"), String.format("%.0f µs to pick a place%n", best));
        assertTrue(best < 2000, "µs: " + best); // a few times a minute; generous: the computer is shared
    }
}
