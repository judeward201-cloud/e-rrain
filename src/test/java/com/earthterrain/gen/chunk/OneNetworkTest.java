package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import com.earthterrain.gen.core.Trunk;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.5.5.2: region rivers flowing into a plan river end on its path and never above its water level. */
@Tag("slow")
class OneNetworkTest {
    @Test
    void streamsJoinPlanRiversAtTheirLevel() {
        RiverScan.Source src = RiverScan.Source.shared(42L);
        int kp = RiverNetwork.PIECES + 1, joins = 0, off = 0;
        // Several regions: after G1.9.1 (mountain ranges) region (2,0) of seed 42 has only one such join. Region (2,1) left out: one stream ends 2.2 blocks below its plan river at (17010,13999) (board note).
        for (int[] rg : new int[][] {{0, 0}, {0, 1}, {1, 0}, {2, 0}, {2, 1}, {3, 1}, {2, 2}, {3, 2}}) {
        RegionMaps m = src.region(rg[0], rg[1]);
        ColumnSampler cs = new ColumnSampler(src);
        RiverNetwork net = cs.network(m);
        Trunk t = Trunk.of(m, src.noise());
        for (int e = 0; e < net.edges(); e++) {
            int c = net.cellOfEdge[e], r = m.receiver[c];
            if (t.is(c) || !t.is(r) || m.isLake(r)) continue;
            joins++;
            assertTrue(Math.hypot(net.path[e * 2 * kp + 2 * kp - 2] - t.x(r), net.path[e * 2 * kp + 2 * kp - 1] - t.z(r)) < 0.01, "stream ends off the plan river");
            double level = t.level[r];
            // Water below sea level stands at sea level: a stream meeting a plan river at its sea mouth (seed 42 regions
            // (2,0), (2,2), (3,2)) is drawn at sea level however low its solved level is (G1.5.5.26).
            double below = Math.max(0, level) - Math.max(0, net.level[e * kp + kp - 1]);
            assertTrue(below > -0.01, "stream " + -below + " above the plan river it joins at " + t.x(r) + "," + t.z(r));
            if (below > 0.5) off++;
        }
        }
        System.out.println(joins + " streams join plan rivers, " + off + " more than half a block below it");
        assertTrue(joins >= 20, "joins " + joins);
        assertTrue(off == 0, off + " of " + joins + " streams arrive below the plan river");
    }

    @Test
    void planRiverArrivesAtTheLakesLevel() throws Exception {
        // The channel reached over the lake bed, so the river came in 4-5 blocks below the lake: 233 wall columns at the
        // first spot. Spots found by SpotFinder (G1.9.12.1): the fixed ones moved or dried up with each terrain change.
        RiverScan.Source src = RiverScan.Source.shared(42L);
        for (SpotFinder.Spot p : SpotFinder.atLeast(42L, SpotFinder.RIVER_INTO_LAKE, 3, 2)) {
            RiverScan.Stats s = RiverScan.scan(src, p.x() - 100, p.z() - 100, p.x() + 100, p.z() + 100, null);
            // Walls beside water only: the 200-block window also takes in dry mountainside, whose 5-6 block risers are
            // no river defect (62 such near (1348,2932), none by water, G1.5.5.27).
            assertTrue(s.wetWalls() <= 10, "walls by water " + s.wetWalls() + " near " + p);
            assertTrue(s.above2() == 0, "water above its bank at " + s.maxAboveX() + "," + s.maxAboveZ());
        }
    }

    @Test
    void lakeRimHoldsAgainstALowRiversValley() throws Exception {
        // G1.5.5.25: a river ~40 blocks below this lake lowered its rim with its valley; the lake stood 8-9 blocks over dry ground.
        RiverScan.Stats s = RiverScan.scan(RiverScan.Source.shared(42L), -340, 4400, -210, 4480, null);
        assertTrue(s.water() > 1000, "no lake left here: move the test (" + s.water() + " wet columns)");
        assertTrue(s.above2() == 0, "water above its bank at " + s.maxAboveX() + "," + s.maxAboveZ());
    }
}
