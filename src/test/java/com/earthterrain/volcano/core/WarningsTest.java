package com.earthterrain.volcano.core;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.quake.core.Shaking;
import org.junit.jupiter.api.Test;

/** Tremors and smoke. */
class WarningsTest {
    @Test
    void tremorsComeMoreOftenTheHarderItRumbles() {
        int hour = 72000;
        int[] n = new int[3];
        double[] rumble = {0, 0.2, 1};
        for (int k = 0; k < 3; k++) for (long t = 0; t < hour; t++) if (Tremor.at(42, t, rumble[k], 1) != null) n[k]++;
        assertEquals(0, n[0]);
        assertTrue(n[1] > 100 && n[1] < 260, "weak: " + n[1]); // every 15 to 35 s
        assertTrue(n[2] > 2 * n[1], "strong: " + n[2]);
        for (long t = 0; t < hour; t++) assertEquals(Tremor.at(42, t, 0.5, 1), Tremor.at(42, t, 0.5, 1));
    }

    @Test
    void theFirstAreFewDeepAndWeak() {
        double[] restless = {0.05, 0.3, 0.6, 0.95};
        int before = 0;
        double deep = 1e9, felt = 0;
        for (double r : restless) {
            int n = 0;
            double strongest = 0, down = 0;
            for (long t = 0; t < 72000 * 10; t++) {
                Tremor k = Tremor.at(7, t, Signs.before(r).rumble(), r);
                if (k == null) continue;
                n++;
                strongest = Math.max(strongest, k.strength(300));
                down = k.deep();
            }
            assertTrue(n > before && down <= deep && strongest > felt, r + ": " + n + ", " + down + " deep, " + strongest);
            before = n;
            deep = down;
            felt = strongest;
            if (r == 0.05) assertTrue(n < 200 && strongest < Shaking.FELT, "at first only heard, every few minutes: " + n + ", " + strongest);
        }
        assertTrue(felt > 4);
    }

    @Test
    void steamBlastsComeWithPausesThatGetShorter() {
        int[] n = new int[3];
        double[] restless = {0.49, 0.52, 0.8};
        long last = -1;
        for (int k = 0; k < 3; k++) for (long t = 0; t < 720_000; t++) if (SteamBlast.at(9, t, restless[k])) {
            n[k]++;
            if (k == 2 && last >= 0) assertTrue(t - last >= SteamBlast.SLOT / 2 && t - last <= 2 * SteamBlast.SLOT, "pause " + (t - last));
            if (k == 2) last = t;
        }
        assertEquals(0, n[0]);
        assertTrue(n[1] >= 100 && n[1] <= 220, "about every five minutes: " + n[1]);
        assertTrue(n[2] >= 580, "every minute: " + n[2]);
        assertFalse(SteamBlast.at(9, 1000, 1));
        Plume.Puff p = new Plume.Puff();
        for (int i = 0; i < SteamBlast.PUFFS; i++) for (double t = 0; t < SteamBlast.LIFE; t += 5) {
            SteamBlast.puff(i, 9, 1000, 1000 + t, 0.7, 0.8, 0.2, p);
            assertTrue(p.alpha >= 0 && p.alpha <= 1 && p.radius < 80 && p.y < 160 && p.y >= 0);
        }
        assertTrue(p.alpha < 0.01, "gone at the end");
    }

    @Test
    void shakingIsLightAndEndsSomewhere() {
        Tremor t = new Tremor(1000, Tremor.MOST, Tremor.DEEP);
        double before = Double.MAX_VALUE;
        for (int d = 0; d < 9000; d += 50) {
            assertTrue(t.strength(d) <= before);
            before = t.strength(d);
            double most = 0;
            for (double tick = 1000; !t.over(d, tick); tick += 0.5) most = Math.max(most, t.shake(d, tick));
            assertTrue(most < 0.5, "degrees: " + most);
            assertEquals(t.strength(d) > Shaking.FELT, most > 0, "felt at " + d);
        }
        assertTrue(t.strength(0) < Shaking.ROCKFALL + 1);
        assertEquals(0, t.shake(6000, 1200));
        assertTrue(t.loudness(5000) > 0.1, "heard further than felt");
        // Sound first, then the shaking.
        assertEquals(0, t.shake(2000, 1000 + t.soundAfter(2000)));
        assertTrue(t.soundAfter(2000) > 0);
    }

    @Test
    void puffsRiseDriftAndGrow() {
        Plume.Puff p = new Plume.Puff();
        for (int i = 0; i < Plume.PUFFS; i++) for (double t = 1e6; t < 1e6 + 3 * Plume.LIFE; t += 37) {
            Plume.puff(i, t, 5, 0.7, 150, 0.8, -0.4, p);
            assertTrue(p.alpha >= 0 && p.alpha <= 1);
            assertTrue(p.radius > 3 && p.radius < 400, "radius " + p.radius);
            assertTrue(p.y > -60 && p.y < Plume.height(0.7) + 150, "height " + p.y);
            if (p.age > 0.5) assertTrue(p.x > 200 && p.z < -50, "with the wind: " + p.x + " " + p.z);
        }
    }

    @Test
    void puffsDoNotPopOrJump() {
        Plume.Puff p = new Plume.Puff();
        double alpha = 0, x = 0, y = 0;
        for (double t = 5e5; t < 5e5 + 2.5 * Plume.LIFE; t++) {
            Plume.puff(7, t, 9, 1, 200, 1, 0, p);
            assertTrue(Math.abs(p.alpha - alpha) < 0.05 || t == 5e5, "alpha " + alpha + " -> " + p.alpha);
            if (alpha > 0.05 && p.alpha > 0.05) assertTrue(Math.hypot(p.x - x, p.y - y) < 3 || t == 5e5);
            alpha = p.alpha; x = p.x; y = p.y;
        }
        Plume.puff(7, 5e5, 9, 0, 200, 1, 0, p);
        assertEquals(0, p.alpha);
    }

    @Test
    void theirPictureEndsBeforeItsEdge() {
        int[] a = Plume.picture(64);
        for (int k = 0; k < 64; k++) for (int at : new int[]{k, 63 * 64 + k, k * 64, k * 64 + 63}) assertEquals(0, a[at] >>> 24);
        assertTrue(a[32 * 64 + 32] >>> 24 > 200);
    }

    /** The smoke drifts as fast as the wind blows, not ten times as fast. */
    @Test
    void smokeDriftsWithTheWind() {
        Plume.Puff p = new Plume.Puff();
        // Puff 0, a minute old: 1200 ticks, less what the wind needed to catch it (240 ticks).
        Plume.puff(0, Plume.LIFE + 1200, 5, 1, 150, Plume.wind(8), 0, p);
        double blown = 8 * (1200 - 240 * (1 - Math.exp(-5))) / 20;
        assertEquals(blown, p.x, p.radius, "a wind of 8 blocks a second carries it that far");
    }

    /** No sky between the column and the crater, at every stage, for steep volcanoes and shields. */
    @Test
    void theColumnStandsOnTheCrater() {
        Plume.Puff p = new Plume.Puff();
        for (double width : new double[] {110, 190, 450}) for (double smoke : new double[] {0.1, 0.3, 0.7, 1}) {
            // The lowest of the steady puffs: its thick middle reaches below the floor, and it is wide, at any time.
            for (int t = 0; t < 4000; t += 97) {
                Plume.puff(Plume.PUFFS, t, 5, smoke, width, 1.1, -0.3, p);
                assertTrue(p.alpha > 0.15 && p.y - 0.6 * p.radius < 0 && p.radius >= 0.2 * width, width + " " + smoke);
            }
            // Each steady puff overlaps the one below.
            double top = 0;
            for (int k = 0; k < Plume.FOOT; k++) {
                Plume.puff(Plume.PUFFS + k, 0, 5, smoke, width, 0, 0, p);
                assertTrue(p.y - 0.6 * p.radius <= top, "gap under puff " + k);
                top = p.y + 0.6 * p.radius;
            }
        }
    }
}
