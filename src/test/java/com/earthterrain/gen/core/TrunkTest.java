package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.5.5.2: plan rivers are part of each region's drainage, the same cells in every region. Seed 42 region 2,0 and its neighbour. */
class TrunkTest {
    static final GenSettings GS = GenSettings.DEFAULT;
    static final WorldNoise WN = new WorldNoise(42L, GS);

    static RegionMaps grid(int rx, int rz) {
        return new RegionMaps(rx, rz, GS.cellsPerRegion(), GS.marginCells(), GS.cellSize());
    }

    @Test
    void cellsTouchAndRunDownTheRiverWithoutLoops() {
        RegionMaps m = grid(2, 0);
        Trunk t = Trunk.of(m, WN);
        assertTrue(t.cells.length > 500, "trunk cells " + t.cells.length);
        int[] place = new int[m.n * m.n];
        for (int k = 0; k < t.cells.length; k++) place[t.cells[k]] = k;
        int ends = 0;
        for (int c : t.cells) {
            int r = t.next[c];
            if (r < 0) {
                // Ends only where the plan river itself ends or leaves the grid: the last cell of a segment that flows on
                // must hand over to the next one (a rounding error once broke flat rivers there and they ran beside themselves).
                int i = c % m.n, j = c / m.n;
                if (i > 0 && j > 0 && i < m.n - 1 && j < m.n - 1) {
                    assertEquals(-1, t.segments.get(t.segment[c]).next(), "river broken at cell " + i + "," + j);
                    ends++;
                }
                continue;
            }
            assertTrue(t.is(r) && Math.abs(r % m.n - c % m.n) <= 1 && Math.abs(r / m.n - c / m.n) <= 1, "next cell touches");
            assertTrue(place[r] > place[c], "next cell is further down");
        }
        assertTrue(ends <= 10, "river ends " + ends);
    }

    @Test
    void neighbouringRegionsHaveTheSameTrunk() {
        RegionMaps a = grid(1, 0), b = grid(2, 0);
        Trunk ta = Trunk.of(a, WN), tb = Trunk.of(b, WN);
        int shared = 0, border = b.rx * b.inner;
        for (int gj = 0; gj < a.inner; gj++) {
            for (int gi = border - a.margin + 1; gi < border + a.margin - 1; gi++) {
                int ca = a.index(gi, gj), cb = b.index(gi, gj);
                assertEquals(ta.is(ca), tb.is(cb), "trunk cell " + gi + "," + gj);
                if (!ta.is(ca)) continue;
                shared++;
                assertEquals(ta.x(ca), tb.x(cb), 1e-6);
                assertEquals(ta.z(ca), tb.z(cb), 1e-6);
                int ra = ta.next[ca], rb = tb.next[cb];
                if (ra >= 0 && rb >= 0) assertEquals(a.globalI(ra) + "," + a.globalJ(ra), b.globalI(rb) + "," + b.globalJ(rb));
            }
        }
        assertTrue(shared > 20, "shared trunk cells " + shared);
    }

    @Test
    void planLevelsNeverRiseAndMeetAtNodes() {
        ContinentalPlan tile = WN.plan(0, 0);
        assertTrue(tile.segments.size() > 100);
        for (ContinentalPlan.Segment s : tile.segments) {
            double[] l = s.waterLevel();
            for (int k = 0; k < l.length; k++) {
                assertTrue(l[k] >= 0, "below the sea");
                if (k > 0) assertTrue(l[k] <= l[k - 1] + 1e-9, "water rises downstream");
            }
            if (s.next() < 0) continue;
            ContinentalPlan.Segment n = tile.segments.get(s.next());
            assertEquals(n.waterLevel()[0], l[l.length - 1], 1e-9);
            assertEquals(n.halfWidth()[0], s.halfWidth()[ContinentalPlan.PIECES], 1e-9);
        }
    }

    @Test
    void regionsHoldTheGroundAtThePlanRivers() {
        // Region 1,1 since the plate map (G1.9.10). Cells stand over the level where a higher plan river runs close by, so the
        // share depends on the river layout: 1.3-5.9% in regions with 1000+ cells (region 2,0: 5.1%), 1.3% here.
        RegionMaps m = RegionPipeline.generate(WN, GS, 1, 1);
        Trunk t = Trunk.of(m, WN);
        int held = 0, over = 0;
        for (int c : t.cells) {
            if (m.height[c] <= 0 || m.isLake(c)) continue;
            if (m.height[c] > Trunk.groundAt(t.level[c]) + 1) over++;
            if (m.height[c] > t.level[c]) held++;
        }
        assertTrue(held > 300, "held " + held);
        assertTrue(over <= held * 0.03, over + " of " + held + " trunk cells stand over the water level");
    }

    @Test
    void regionDrainageFollowsThePlanRivers() {
        RegionMaps m = RegionPipeline.generate(WN, GS, 2, 0);
        Trunk t = Trunk.of(m, WN);
        boolean[] dry = t.dry(m);
        int on = 0, rises = 0, without = 0;
        for (int c : t.cells) {
            int r = t.next[c], i = c % m.n, j = c / m.n;
            if (r < 0 || m.height[c] <= 0 || i == 0 || j == 0 || i == m.n - 1 || j == m.n - 1) continue;
            on++;
            assertEquals(r, m.receiver[c], "plan river leaves its path at " + i + "," + j);
            // Rises only where the river fills a basin (a lake) or a second plan river's bank reaches over it.
            if (m.height[r] > m.height[c] + 1e-3) rises++;
            if (dry[c]) without++;
            // The region is worked out on a wider grid (G1.5.5.36): it can know that a cell is dry where the finished map alone can't tell.
            else assertTrue(m.isLake(c) || m.river[c] != 0 || m.flow[c] < Trunk.DRY_FLOW, "plan river is a river");
        }
        assertTrue(on > 300, "cells checked " + on);
        assertTrue(without <= on * 0.2, without + " of " + on + " plan river cells have no water");
        assertTrue(rises <= on * 0.03, rises + " of " + on + " valley floor cells rise");
    }

    /**
     * G1.5.5.2.2: the valley floor is as wide as the drawn channel (whose ragged edge reaches 1.4 half-widths out). Plan
     * levels can lie far below the ground; a channel drawn over higher hillside made V-shaped ravines with walls.
     */
    @Test
    void valleyFloorIsAsWideAsTheChannel() {
        RegionMaps m = RegionPipeline.generate(WN, GS, 2, 0);
        Trunk t = Trunk.of(m, WN);
        int cs = m.cellSize, near = 0, high = 0, step = ContinentalPlan.CARVE_STEP;
        double ox = m.originX, oz = m.originZ;
        for (int c = 0; c < m.n * m.n; c++) {
            if (m.height[c] <= 0 || t.is(c) || m.isLake(c)) continue;
            double x = ox + (c % m.n + 0.5) * cs, z = oz + (c / m.n + 0.5) * cs, lowest = Double.MAX_VALUE;
            boolean in = false;
            for (ContinentalPlan.Segment sg : t.segments) {
                double[] p = sg.path();
                for (int k = 0; k < ContinentalPlan.PIECES; k += step) {
                    double ax = p[2 * k], az = p[2 * k + 1], dx = p[2 * k + 2 * step] - ax, dz = p[2 * k + 2 * step + 1] - az, len2 = dx * dx + dz * dz;
                    double u = len2 > 0 ? Grid.clamp(((x - ax) * dx + (z - az) * dz) / len2, 0, 1) : 0;
                    double d = Math.hypot(ax + dx * u - x, az + dz * u - z);
                    if (d > Math.max(sg.halfWidth()[k], sg.halfWidth()[k + step]) * 1.4) continue;
                    in = true;
                    lowest = Math.min(lowest, Trunk.groundAt(sg.waterLevelAt(k + step * u)));
                }
            }
            if (!in) continue;
            near++;
            if (m.height[c] > lowest + 4) high++;
        }
        assertTrue(near > 300, "cells beside plan rivers " + near);
        assertTrue(high <= near * 0.03, high + " of " + near + " cells under a plan river's channel stand high over its water");
    }

    /** G1.9.15.2.7: a plan river goes on through a small pocket under sea level, but the open sea still ends it. */
    @Test
    void riverGoesOnThroughASmallPocket() {
        RegionMaps m = grid(2, 0);
        Trunk t = Trunk.of(m, WN);
        float[] h = new float[m.n * m.n];
        java.util.Arrays.fill(h, 10);
        int c = -1; // a cell well inside with land further down the river
        for (int k : t.cells) {
            int i = k % m.n, j = k / m.n;
            if (i > 60 && j > 60 && i < m.n - 61 && j < m.n - 61 && t.next[k] >= 0 && t.next[t.next[k]] >= 0) { c = k; break; }
        }
        assertTrue(c >= 0, "no trunk cell to test");
        h[c] = -1;
        assertTrue(Drainage.throughPockets(h, m.n, t)[c], "single cell under the sea ends the river");
        assertEquals(t.next[c], Drainage.compute(h, m.n, t).receiver[c]);
        for (int j = -20; j <= 20; j++) for (int i = -20; i <= 20; i++) h[c + j * m.n + i] = -1;
        assertTrue(!Drainage.throughPockets(h, m.n, t)[c], "a sea of 41x41 cells is no pocket");
        assertEquals(-1, Drainage.compute(h, m.n, t).receiver[c]);
    }

    /** A pocket cut by the grid's edge is judged by all of it, as the region next to it does; else a river ends at their border. */
    @Test
    void pocketAtTheGridsEdgeIsFollowedOutside() {
        RegionMaps m = grid(2, 0);
        Trunk t = Trunk.of(m, WN);
        int tested = 0;
        for (int c : t.cells) {
            int i = c % m.n, j = c / m.n;
            if (i < 1 || i > 20 || j < 2 || j > m.n - 3) continue;
            float[] h = new float[m.n * m.n];
            java.util.Arrays.fill(h, 10);
            for (int q = 0; q <= i; q++) h[j * m.n + q] = -1; // a creek from the river to the edge
            int o = t.next[c];
            while (o >= 0 && h[o] <= 0) o = t.next[o];
            if (o < 0) continue;
            t.beyond = (x, z) -> 10;
            assertTrue(Drainage.throughPockets(h, m.n, t)[c], "a creek ending just outside is a pocket");
            t.beyond = (x, z) -> -1;
            assertTrue(!Drainage.throughPockets(h, m.n, t)[c], "an arm of the open sea ends the river");
            tested++;
        }
        assertTrue(tested > 0, "no trunk cell near the edge to test");
    }
}
