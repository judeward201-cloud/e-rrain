package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.Volcanoes.Volcano;
import com.earthterrain.volcano.core.EruptionClock.Eruption;
import org.junit.jupiter.api.Test;

class FountainTest {
    private static final Fountain.Blob B = new Fountain.Blob();

    @Test
    void standsOnTheVentWithoutAGap() {
        for (boolean shield : new boolean[]{true, false}) for (double high : new double[]{4, 15, 60, 170}) for (int t = 0; t < 2000; t += 7) {
            double wide = Fountain.width(shield, 100), top = -1e9, bottom = 1e9;
            for (int k = 0; k < Fountain.FOOT; k++) {
                Fountain.blob(Fountain.BLOBS - Fountain.FOOT + k, Fountain.BLOBS, t, 9, shield, high, wide, B);
                if (k > 0) assertTrue(B.y - B.radius < top, "dome in one piece");
                bottom = Math.min(bottom, B.y - B.radius);
                top = Math.max(top, B.y + B.radius);
                assertTrue(B.alpha > 0.5);
            }
            assertTrue(bottom < 0, "reaches into the ground");
        }
    }

    @Test
    void steepBurstsShieldIsSteadyBroadAndLower() {
        double[] lo = {9, 9}, hi = {0, 0}, wide = {0, 0}, top = {0, 0};
        for (int s = 0; s < 2; s++) {
            boolean shield = s == 1;
            double high = Fountain.height(shield, 20), from = Fountain.width(shield, 150);
            for (int t = 0; t < 6000; t += 10) {
                double p = Fountain.power(5, t, shield);
                assertTrue(p > 0 && p <= 1.001);
                lo[s] = Math.min(lo[s], p);
                hi[s] = Math.max(hi[s], p);
                for (int i = 0; i < Fountain.BLOBS; i++) {
                    Fountain.blob(i, Fountain.BLOBS, t, 5, shield, high, from, B);
                    if (B.alpha <= 0) continue;
                    assertTrue(B.y < high * 1.05 + B.radius);
                    top[s] = Math.max(top[s], B.y);
                    if (B.y > 0) wide[s] = Math.max(wide[s], Math.hypot(B.x, B.z) / high);
                }
            }
        }
        assertTrue(hi[0] > 2.5 * lo[0] && hi[1] < 1.4 * lo[1]);
        assertTrue(wide[1] > wide[0]);
        assertTrue(top[0] > 1.5 * top[1] && top[1] > 50);
    }

    @Test
    void blobsDoNotJumpOrFlash() {
        for (int i = 0; i < Fountain.BLOBS; i += 9) {
            double x = 0, y = 0, a = 0;
            for (double t = 1e6; t < 1e6 + 1500; t += 0.5) {
                // Growing, then slowly sinking, as in the game.
                Fountain.blob(i, Fountain.BLOBS, t, 5, false, Math.min(150, 0.75 * (t - 1e6)) - 0.01 * (t - 1e6), 5, B);
                if (t > 1e6 + 20) assertTrue(Math.abs(B.alpha - a) < 0.2, "opacity " + a + " -> " + B.alpha);
                if (a > 0 && B.alpha > a) assertTrue(Math.hypot(B.x - x, B.y - y) < 2.5 || a < 0.05);
                x = B.x; y = B.y; a = B.alpha;
            }
        }
    }

    @Test
    void asStrongAsTheChamberPresses() {
        double lo = 1, hi = 0;
        for (Volcano v : EruptionClockTest.volcanoes(777)) {
            Eruption e = new EruptionClock(777).eruption(v, 1);
            if (e == null) continue;
            assertEquals(0, Fountain.strength(v, e, e.start() - 0.01));
            double before = 1.0001;
            for (double t = e.start(); t < e.end(); t += (e.end() - e.start()) / 20) {
                double now = Fountain.strength(v, e, t);
                assertTrue(now > 0 && now <= before, "falls as the chamber empties");
                before = now;
            }
            assertEquals(0, Fountain.strength(v, e, e.end()));
            // The same volcano after a longer quiet time, whose longer warning tells of more pressure.
            Eruption more = new Eruption(1, e.smoke() - 0.1, e.rumbling(), e.start(), e.end(), e.cold(), e.lava(), e.seed());
            assertTrue(Fountain.strength(v, more, e.start()) >= Fountain.strength(v, e, e.start()));
            lo = Math.min(lo, Fountain.strength(v, e, e.start()));
            hi = Math.max(hi, Fountain.strength(v, e, e.start()));
        }
        assertTrue(lo >= 0.5 && hi <= 1 && hi > lo + 0.1, lo + " to " + hi);
    }
}
