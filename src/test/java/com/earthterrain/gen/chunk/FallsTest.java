package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.Falls;
import com.earthterrain.gen.core.RegionMaps;
import com.earthterrain.gen.core.RiverNetwork;
import com.earthterrain.gen.core.RockField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Vertical waterfalls on side streams at the edge of hard rock (G1.9.15.2.1). */
@Tag("slow")
class FallsTest {
    private static final int KP = RiverNetwork.PIECES + 1;
    private static RiverScan.Source src;
    private static RegionMaps m;
    private static RiverNetwork net;

    @BeforeAll
    static void build() {
        src = RiverScan.Source.shared(42);
        m = src.region(0, 0);
        net = new ColumnSampler(src).network(m);
    }

    /** Streams have falls; plan rivers and wide streams, which are boated, have none. */
    @Test
    void onSideStreamsOnly() {
        assertTrue(net.falls.size() >= 10, "only " + net.falls.size());
        int drops = 0;
        for (int e = 0; e < net.edges(); e++) for (int k = 0; k < KP; k++) {
            if (net.drop[e * KP + k] == 0) continue;
            drops++;
            assertTrue(!net.plan[e], "fall on a plan river");
            assertTrue(net.drawWidth[e * KP + k] <= Falls.MAX_HALF_WIDTH);
        }
        assertEquals(net.falls.size(), drops);
    }

    /** The rock at the lip is hard, and the stream below runs into softer rock. */
    @Test
    void atTheEdgeOfHardRock() {
        RockField rf = new RockField(src.noise());
        int hard = 0, all = 0;
        for (Falls.Fall f : net.falls) {
            if (f.step() > 0) continue; // FallStairsTest
            all++;
            rf.column((int) Math.floor(f.x()), (int) Math.floor(f.z()));
            if (rf.hardness(f.top() - 2) > 0.95) hard++;
        }
        assertTrue(hard >= 0.95 * all, hard + " of " + all); // the network reads the rock without the lattice: a little off
    }

    /** Water never rises downstream, falls included. */
    @Test
    void levelsNeverRise() {
        for (int e = 0; e < net.edges(); e++) {
            for (int k = 1; k < KP; k++) assertTrue(net.level[e * KP + k] + net.drop[e * KP + k] <= net.level[e * KP + k - 1] + 1e-6);
            if (net.next[e] >= 0 && !net.plan[net.next[e]]) assertEquals(net.level[e * KP + KP - 1], net.level[net.next[e] * KP], 1e-6);
        }
    }

    /** In blocks: nearly flat water, one sheer drop with falling water before it, a pool deeper than the stream. */
    @Test
    void drawnAsOneDropIntoAPool() {
        int good = 0, n = Math.min(40, net.falls.size());
        for (Falls.Fall f : net.falls.subList(0, n)) {
            ColumnSampler cs = new ColumnSampler(src);
            int x0 = (int) Math.floor(f.x()), z0 = (int) Math.floor(f.z());
            cs.prepareRivers(x0 - 8, z0 - 8, x0 + 8, z0 + 8);
            ColumnSampler.Column c = new ColumnSampler.Column();
            int curtain = 0, deepest = 0, top = Integer.MIN_VALUE, foot = Integer.MAX_VALUE;
            for (int z = z0 - 8; z <= z0 + 8; z++) for (int x = x0 - 8; x <= x0 + 8; x++) {
                cs.sample(x, z, c);
                if (c.fallTop == Integer.MIN_VALUE) continue;
                curtain++;
                top = Math.max(top, c.fallTop);
                foot = Math.min(foot, c.waterTop);
                deepest = Math.max(deepest, c.waterTop - c.surfaceY);
            }
            if (curtain > 0 && top - foot >= Falls.MIN_DROP - 1 && deepest >= 2) good++;
            else System.out.printf("not drawn: %d falling, %d -> %d, deep %d: %s%n", curtain, top, foot, deepest, f);
        }
        assertTrue(good >= 0.9 * n, good + " of " + n);
    }
}
