package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** Priority-Flood correctness (spec, Testing): every land cell drains to the sea or the region edge, without cycles. */
class DrainageTest {
    @Test
    void roughGroundWithPitsDrains() {
        // White noise: almost every cell is next to a pit, the worst case for the flood.
        for (long seed = 1; seed <= 5; seed++) {
            int n = 128;
            Random r = new Random(seed);
            float[] h = new float[n * n];
            for (int c = 0; c < h.length; c++) h[c] = r.nextFloat() * 900 - 60;
            check(h, n, Drainage.compute(h, n));
        }
    }

    @Test
    void flatGroundAndDeepBowlDrain() {
        int n = 96;
        float[] flat = new float[n * n], bowl = new float[n * n];
        java.util.Arrays.fill(flat, 700);
        for (int c = 0; c < bowl.length; c++) bowl[c] = (float) (5 + 20 * Math.hypot(c % n - 48, c / n - 48));
        check(flat, n, Drainage.compute(flat, n));
        check(bowl, n, Drainage.compute(bowl, n));
    }

    @Test
    void finishedRegionDrains() {
        WorldNoise wn = new WorldNoise(8675309L, GenSettings.DEFAULT);
        RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, 0, 0);
        Drainage d = Drainage.compute(m.height, m.n, Trunk.of(m, wn));
        check(m.height, m.n, d, Trunk.of(m, wn));
        // The saved receivers come from a wider grid (G1.5.5.36), whose edge lies elsewhere: a few cells near this one's drain another way.
        int own = 0, other = 0;
        for (int j = m.margin; j < m.margin + m.inner; j++) for (int i = m.margin; i < m.margin + m.inner; i++) {
            own++;
            if (d.receiver[j * m.n + i] != m.receiver[j * m.n + i]) other++;
        }
        assertTrue(other < own * 0.01, other + " of " + own + " saved receivers are not the final terrain's");
        // They never run in a ring.
        for (int c = 0; c < m.receiver.length; c++) {
            int at = c, steps = 0;
            while (at >= 0 && steps++ <= m.receiver.length) at = m.receiver[at];
            assertTrue(at < 0, "the water of cell " + c + " runs in a ring");
        }
    }

    private static void check(float[] h, int n, Drainage d) {
        check(h, n, d, null);
    }

    private static void check(float[] h, int n, Drainage d, Trunk trunk) {
        int[] place = new int[h.length];
        java.util.Arrays.fill(place, -1);
        for (int k = 0; k < d.order.length; k++) {
            assertEquals(-1, place[d.order[k]], "cell popped twice");
            place[d.order[k]] = k;
        }
        for (int c = 0; c < h.length; c++) {
            int i = c % n, j = c / n, r = d.receiver[c];
            // Plan rivers drain through a bed below the ground.
            if (trunk == null || !trunk.is(c)) assertTrue(d.filled[c] >= h[c], "filled below the ground at " + c);
            boolean outlet = h[c] <= 0 || i == 0 || j == 0 || i == n - 1 || j == n - 1;
            if (outlet) {
                assertEquals(-1, r, "an outlet drains nowhere");
                continue;
            }
            assertFalse(r < 0, "land cell " + i + "," + j + " (h " + h[c] + ") has no way down");
            assertTrue(Math.abs(r % n - i) <= 1 && Math.abs(r / n - j) <= 1 && r != c, "receiver is a neighbour");
            // Filled height falls and the pop order goes back on every step: no cycles, so every path ends at an outlet.
            assertTrue(d.filled[r] < d.filled[c], "filled height must fall at " + i + "," + j);
            assertTrue(place[r] < place[c], "receiver must come before its giver in the pop order at " + i + "," + j);
        }
    }
}
