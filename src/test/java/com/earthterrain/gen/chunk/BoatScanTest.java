package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.chunk.BoatScan.Kind;
import com.earthterrain.gen.chunk.BoatScan.Stop;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** How {@link BoatScan} reads the obstacles on a river (G1.9.15.2.4). */
class BoatScanTest {
    private static Stop step(double up) { return new Stop(up, 0, 0, Kind.STEP, 1); }

    private static BoatScan.Result river(List<Stop> stops) {
        return BoatScan.summary(1000, 1000, 0, 0, 0, 0, 70, stops);
    }

    @Test
    void stepsStopOnlyAVanillaBoat() {
        BoatScan.Result r = river(List.of(step(200), step(220), step(700)));
        assertEquals(200, r.vanilla());
        assertEquals(1000, r.climbing());
        assertEquals(3, r.steps());
        assertEquals(2, r.rapids());
        assertEquals(480, r.flat());
    }

    @Test
    void aFallStopsEveryBoat() {
        assertEquals(500, river(List.of(step(200), new Stop(500, 0, 0, Kind.FALL, 4), step(700))).climbing());
    }

    /** The longest river of seed 42 from the sea at (58533,56946): a boat gets up it, a vanilla one stops at the first step. */
    @Test
    @Tag("slow")
    void aBoatFollowsAMainRiverUpFromTheSea() {
        RiverScan.Source src = RiverScan.Source.shared(42);
        BoatScan.Result r = BoatScan.scan(src, BoatScan.stems(src, 0, 0).getFirst().lowest(3000));
        assertTrue(r.steps() > 0 && r.vanilla() < 2500, "steps " + r.steps() + ", vanilla boat " + r.vanilla());
        assertTrue(r.climbing() > 2900, "boat gets " + r.climbing() + " of " + r.length() + ": " + r.stops());
    }

    @Test
    void joinsDryBlocksAndPackedSteps() {
        Stop narrow = new Stop(10, 0, 0, Kind.NARROW, 1), dry = new Stop(11, 0, 0, Kind.DRY, 1);
        // Moves from the head, falling toward it: two gap blocks, three steps in a row, then two steps in a row.
        List<Stop> out = BoatScan.join(List.of(narrow, dry, step(20), step(21), step(22), step(30), step(31)), List.of(90, 89, 80, 79, 78, 60, 59));
        assertEquals(List.of(new Stop(10, 0, 0, Kind.DRY, 2), new Stop(20, 0, 0, Kind.STEEP, 3), step(30), step(31)), out);
    }

    /** A giant fall has a path round it: a boat's way goes on above it (G1.9.15.2.5). */
    @Test
    void giantFallsDontEndTheWay() {
        BoatScan.Result r = river(List.of(step(200), new Stop(500, 0, 0, Kind.GIANT, 60), step(700)));
        assertEquals(1000, r.climbing());
        assertEquals(200, r.vanilla());
    }

    /** G1.9.15.2.7: this main river ran out in a hollow under sea level. */
    @Test
    @Tag("slow")
    void mainRiverGoesOnThroughAHollowUnderTheSea() {
        riverAt(new int[][]{{49720, 41160}, {49800, 41120}, {49900, 41110}, {50000, 41110}});
    }

    /**
     * No dams with the default settings, and no falls in their place (G1.9.15.2.12): the river's own line is wet all along, its steps at most 2.
     * Seed 42: a river crossed another 22 blocks lower; seed 777: two crossed 87 apart, and a bend at the edge of a wide river with a dam of 13.
     */
    @Test
    @Tag("slow")
    void mainRiversHaveNoDams() {
        noDams(42, 16871, 4354);
        noDams(777, 62972, 23256);
        noDams(777, 57438, 31552);
    }

    /** Seed 8675309 (38533,59005): 535 beside 531 in one bend, three water steps right behind each other, which stop a boat (G1.9.15.2.16). */
    @Test
    @Tag("slow")
    void noStepsInARowInAHairpin() {
        int x0 = 38543 - 12, z0 = 59006 - 12, n = 25, wet = 0;
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(8675309));
        cs.prepareRivers(x0, z0, x0 + n - 1, z0 + n - 1);
        ColumnSampler.Column c = new ColumnSampler.Column();
        int[] water = new int[n * n];
        for (int i = 0; i < n * n; i++) {
            cs.sample(x0 + i % n, z0 + i / n, c);
            water[i] = c.waterTop > c.surfaceY ? c.waterTop : Integer.MIN_VALUE;
            if (water[i] != Integer.MIN_VALUE) wet++;
        }
        assertTrue(wet > 60, "no river there: " + wet + " water columns");
        for (int i = 0; i < n * n; i++) for (int d : new int[]{1, n}) {
            if (d == 1 ? i % n + 3 >= n : i + 3 * n >= n * n) continue;
            boolean all = true;
            for (int k = 0; k <= 3; k++) all &= water[i + k * d] != Integer.MIN_VALUE;
            assertTrue(!all || Math.abs(water[i] - water[i + 3 * d]) < 3, "three steps in a row at " + (x0 + i % n) + "," + (z0 + i / n));
        }
    }

    private static void noDams(long seed, int x, int z) {
        LineScan.Count n = LineScan.scan(new ColumnSampler(RiverScan.Source.shared(seed)), x, z, 160);
        assertTrue(n.blocks() > 200, "no main river at " + x + "," + z);
        assertEquals(0, n.dry(), "dry blocks across the river at " + x + "," + z + ": " + n);
        assertTrue(n.max() <= 2, "a fall in the river at " + x + "," + z + ": " + n);
    }

    private static void riverAt(int[][] line) {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(42));
        for (int[] p : line) {
            ColumnSampler.Column c = new ColumnSampler.Column();
            cs.sample(p[0], p[1], c);
            assertTrue(c.river && c.waterTop > c.surfaceY, "no river at " + p[0] + "," + p[1] + ": ground " + c.surfaceY);
        }
    }
}
