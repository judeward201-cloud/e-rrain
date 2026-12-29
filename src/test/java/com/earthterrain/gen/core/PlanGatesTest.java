package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Plan rivers go on over the border of two plan tiles (G1.5.5.30): one way, at one level, whichever tile is built first. */
class PlanGatesTest {
    private static final long SEED = 12345;
    private static final WorldNoise WN = new WorldNoise(SEED, GenSettings.DEFAULT);

    /** The segments of both tiles that end just over their shared border z = 0, on land. */
    private static List<ContinentalPlan.Segment> crossing(WorldNoise wn) {
        List<ContinentalPlan.Segment> out = new ArrayList<>();
        for (int tz = -1; tz <= 0; tz++) for (ContinentalPlan.Segment g : wn.plan(-1, tz).segments) {
            if (g.next() < 0 && Math.abs(g.bz()) == 128 && g.az() * g.bz() < 0 && Terrain.heightAt(wn, GenSettings.DEFAULT, g.bx(), g.bz(), 0) > 0) out.add(g);
        }
        return out;
    }

    private static ContinentalPlan.Segment startingAt(double x, double z) {
        for (ContinentalPlan.Segment g : WN.plan(-1, z < 0 ? -1 : 0).segments) if (g.ax() == x && g.az() == z) return g;
        return null;
    }

    @Test
    void riversGoOnInTheNextTileAtTheirLevel() {
        List<ContinentalPlan.Segment> over = crossing(WN);
        assertTrue(over.size() >= 5, "rivers over the border: " + over.size());
        for (ContinentalPlan.Segment g : over) {
            String at = "river over (" + g.bx() + "," + g.bz() + ")";
            ContinentalPlan.Segment to = startingAt(g.bx(), g.bz());
            assertNotNull(to, at + " ends there");
            assertEquals(g.waterLevel()[ContinentalPlan.CARVE_PIECES], to.waterLevel()[0], 0.01, at + ": level");
            assertFalse(to.bx() == g.ax() && to.bz() == g.az(), at + " turns straight back");
        }
    }

    @Test
    void sameRiversWhicheverTileComesFirst() {
        WorldNoise other = new WorldNoise(SEED, GenSettings.DEFAULT);
        other.plan(-1, 0); // WN's test order starts with (-1, -1)
        List<ContinentalPlan.Segment> a = crossing(WN), b = crossing(other);
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.get(i).bx(), b.get(i).bx());
            assertArrayEquals(a.get(i).waterLevel(), b.get(i).waterLevel());
        }
    }

    /** The region's trunk follows such a river over the border: its cells lead on, never upward, well past it. */
    @Test
    void trunkRunsOverTheBorder() {
        int cs = 32, n = 96, followed = 0;
        for (ContinentalPlan.Segment g : crossing(WN)) {
            double[] p = g.path(); // the path's own ends: meanders move the nodes
            double ex = p[p.length - 2], ez = p[p.length - 1];
            double ox = Math.floor(g.bx() / cs) * cs - n / 2 * cs, oz = -n / 2 * cs;
            Trunk t = Trunk.build(ContinentalPlan.segmentsNear(WN::plan, ox, oz, ox + n * cs, oz + n * cs), n, ox, oz, cs);
            int c = (int) ((p[1] - oz) / cs) * n + (int) ((p[0] - ox) / cs);
            assertTrue(t.is(c));
            int steps = 0;
            for (; t.next[c] >= 0 && steps < n * n; c = t.next[c], steps++) {
                assertTrue(t.level[t.next[c]] <= t.level[c] + 1e-6, "river rises after (" + t.x(c) + "," + t.z(c) + ")");
            }
            assertTrue(steps < n * n, "the river runs in a ring");
            if (Math.hypot(t.x(c) - ex, t.z(c) - ez) > 100) followed++;
            else fail("river from (" + g.ax() + "," + g.az() + ") stops at the border, (" + t.x(c) + "," + t.z(c) + ")");
        }
        assertTrue(followed > 0);
    }
}
