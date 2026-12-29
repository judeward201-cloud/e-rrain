package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** River deltas (G1.9.15.3). */
class DeltasTest {
    private static final Simplex NOISE = new WorldNoise(5, GenSettings.DEFAULT).surface;

    /** A river along x that ends 100 blocks out in the sea. */
    private static ContinentalPlan.Segment river(double flow) {
        int p = ContinentalPlan.PIECES, k = ContinentalPlan.CARVE_PIECES + 1;
        double[] path = new double[2 * p + 2], hw = new double[p + 1];
        for (int q = 0; q <= p; q++) path[2 * q] = -156 + 8 * q;
        Arrays.fill(hw, 40);
        return new ContinentalPlan.Segment(0, 0, 0, -1, -156, 0, 100, 0, 1, 0, flow, path, new double[k], new double[k], new boolean[k], hw, 0, new double[k], new double[k], null, new boolean[k]);
    }

    private static Deltas.Delta grow(double depth, double volume) {
        ContinentalPlan.Segment s = river(2000);
        return Deltas.grow((x, z) -> x < 0 ? Math.min(20, 1 - x / 20) : -Math.min(depth, x / 10), NOISE, s, List.of(s), 0.4, volume);
    }

    @Test
    void shallowSeaGetsADeltaDeepSeaNone() {
        Deltas.Delta d = grow(15, 1e8);
        assertNotNull(d);
        assertTrue(d.mouths >= 2, "mouths " + d.mouths);
        assertNull(grow(250, 3e7));
    }

    @Test
    void moreSedimentMakesMoreLand() {
        assertTrue(grow(15, 2e8).land > 1.5 * grow(15, 6e7).land);
    }

    @Test
    void wavesTakeTheSediment() {
        WorldNoise wn = new WorldNoise(5, GenSettings.DEFAULT);
        List<ContinentalPlan.Segment> s = List.of(river(2000));
        assertEquals(0, wn.deltas.volume(s, s.get(0), 0.9));
        assertTrue(wn.deltas.volume(s, s.get(0), 0.3) > wn.deltas.volume(s, s.get(0), 0.65));
    }

    /** Every branch is water all the way from the old coast to the open sea, and every mouth is one of its own. */
    @Test
    void branchesReachTheSea() {
        for (double volume : new double[]{6e7, 1e8, 2e8}) {
            Deltas.Delta d = grow(15, volume);
            for (Deltas.Branch b : d.branches) {
                double[] p = b.path();
                for (int k = 0; k + 1 < b.halfWidth().length; k++) for (int q = 0; q < 8; q++) {
                    double x = p[2 * k] + (p[2 * k + 2] - p[2 * k]) * q / 8, z = p[2 * k + 1] + (p[2 * k + 3] - p[2 * k + 1]) * q / 8;
                    if (x < 0) continue;
                    assertTrue(Deltas.shape(List.of(d), x, z, -x / 10 + d.sediment(x, z), 0, 0) < -1.5, "dry at " + x + "," + z);
                }
                double x = p[p.length - 2], z = p[p.length - 1];
                assertTrue(-Math.min(15, x / 10) + d.sediment(x, z) < -1.5, "ends in land at " + x + "," + z);
            }
        }
    }

    /** The biggest delta of this plan tile was lost because its last lobes lay a little too close together (G1.9.15.3.1). */
    @Test
    void bigDeltaDoesNotHangOnChance() {
        Deltas.Delta d = new WorldNoise(777, GenSettings.DEFAULT).deltas.tile(-1, -1).stream().filter(o -> o.x == -16000 && o.z == -48256).findFirst().orElse(null);
        assertNotNull(d);
        assertTrue(d.mouths >= 2 && d.land > 2e6, d.mouths + " mouths, " + d.land);
    }

    /** Rivers either side of a plan tile border see each other, and agree which is bigger (G1.9.15.3.2). */
    @Test
    void riversSeeEachOtherAcrossTileBorders() {
        int t = ContinentalPlan.TILE_BLOCKS;
        ContinentalPlan.Segment a = at(0, 0, t - 500, 9000, 300), b = at(1, 0, t + 1500, 9000, 300), far = at(0, 0, t / 2.0, t / 2.0, 300);
        assertTrue(Deltas.tilesNear(a).stream().anyMatch(q -> q[0] == 1 && q[1] == 0));
        assertTrue(Deltas.tilesNear(b).stream().anyMatch(q -> q[0] == 0 && q[1] == 0));
        assertEquals(1, Deltas.tilesNear(far).size());
        assertTrue(Deltas.BIGGEST.compare(a, b) < 0 && Deltas.BIGGEST.compare(b, a) > 0);
        assertTrue(Deltas.BIGGEST.compare(at(1, 0, 0, 0, 400), a) < 0);
    }

    private static ContinentalPlan.Segment at(int tx, int tz, double x, double z, double flow) {
        return new ContinentalPlan.Segment(tx, tz, 0, -1, x - 256, z, x, z, 1, 0, flow, null, null, null, null, null, 0, null, null, null, null);
    }

    /** A small hollow behind the new land silts up; one with a plan river, a deep one or a big one stays a lake (G1.9.15.3.2). */
    @Test
    void smallHollowsSiltUp() {
        assertEquals(4, hollow(3, 1, false), 0.01);
        assertEquals(1, hollow(3, 1, true), 0.01);
        assertEquals(1, hollow(12, 1, false), 0.01);
        assertEquals(-3, hollow(3, -3, false), 0.01);
    }

    /** Height of the middle of a square hollow in ground at 4, half of it marked as delta, after silting. */
    private static float hollow(int size, float floor, boolean river) {
        int n = 32, mid = 16 * n + 16;
        float[] h = new float[n * n], filled = new float[n * n];
        byte[] mark = new byte[n * n];
        int[] plan = new int[n * n];
        Arrays.fill(h, 4);
        Arrays.fill(filled, 4);
        Arrays.fill(plan, -1);
        for (int j = 16 - size / 2; j < 16 - size / 2 + size; j++) for (int i = 16 - size / 2; i < 16 - size / 2 + size; i++) {
            h[j * n + i] = floor;
            if (i >= 16) mark[j * n + i] = 1;
        }
        if (river) plan[mid] = 0;
        Deltas.silt(h, filled, mark, plan, n);
        return h[mid];
    }

    /** A region asks only for the mouths near it (G5.2.7): whichever is asked for first, the deltas are the same. */
    @Test
    void sameInAnyOrder() {
        List<Deltas.Delta> all = new WorldNoise(777, GenSettings.DEFAULT).deltas.tile(0, 0);
        assertTrue(all.size() >= 2);
        WorldNoise wn = new WorldNoise(777, GenSettings.DEFAULT);
        for (int k = all.size() - 1; k >= 0; k--) {
            Deltas.Delta a = all.get(k), b = null;
            for (Deltas.Delta d : wn.deltas.near(a.x, a.z, a.x + 1, a.z + 1)) if (d.x == a.x && d.z == a.z) b = d;
            assertNotNull(b);
            assertArrayEquals(a.height, b.height);
            assertEquals(a.branches.size(), b.branches.size());
        }
        assertEquals(all.size(), wn.deltas.tile(0, 0).size());
    }

    /** Seed 42 (64640,-47232) lies across a region border that is a plan tile border too: both sides raise and cut the same cells. */
    @Test
    void sameAcrossBorders() {
        WorldNoise a = new WorldNoise(42, GenSettings.DEFAULT), b = new WorldNoise(42, GenSettings.DEFAULT);
        assertFalse(b.deltas.near(66000, -47300, 66100, -47200).isEmpty(), "not seen from the next plan tile");
        int same = shared(base(a, 7, -6), base(b, 8, -6));
        // Seed 777 (57728,44672) lies across a region border inside a plan tile.
        same += shared(base(new WorldNoise(777, GenSettings.DEFAULT), 6, 5), base(new WorldNoise(777, GenSettings.DEFAULT), 7, 5));
        assertTrue(same > 40, "only " + same + " delta cells at the borders");
    }

    /** Delta cells in the strip both regions hold, all alike. */
    private static int shared(RegionMaps... m) {
        int same = 0;
        for (int c = 0; c < m[0].height.length; c++) {
            int i = m[0].globalI(c) - m[1].globalI(0), j = m[0].globalJ(c) - m[1].globalJ(0);
            if (i < 0 || j < 0 || i >= m[1].n || j >= m[1].n) continue;
            int o = j * m[1].n + i;
            assertEquals(m[0].delta[c], m[1].delta[o]);
            assertEquals(m[0].height[c], m[1].height[o], 1e-3);
            if (m[0].delta[c] != 0) same++;
        }
        return same;
    }

    private static RegionMaps base(WorldNoise wn, int rx, int rz) {
        GenSettings s = GenSettings.DEFAULT;
        RegionMaps m = new RegionMaps(rx, rz, s.cellsPerRegion(), s.marginCells(), s.cellSize());
        Terrain.base(m, s, wn);
        Deltas.apply(m, wn);
        assertNotNull(m.delta);
        return m;
    }
}
