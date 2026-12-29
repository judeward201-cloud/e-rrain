package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.7.2.1.10: some hard, open coasts stand as high cliffs; the lift comes and goes gradually, and keeps off soft rock, rivers and lakes. */
class SeaCliffsTest {
    @Test
    void liftFollowsRockWithoutJumps() {
        assertEquals(0, SeaCliffs.height(0, 1.5), "ordinary rock");
        assertEquals(0, SeaCliffs.height(0.5, 0.5), "shale");
        assertTrue(SeaCliffs.height(0.6, 1.5) >= 44 && SeaCliffs.height(0.3, 1.5) > 20);
        for (double t = -1; t < 1; t += 0.01) assertTrue(Math.abs(SeaCliffs.height(t + 0.01, 1.5) - SeaCliffs.height(t, 1.5)) < 4, "jump at " + t);
        // Going inland over ground that rises: a sheer face, then never more than a gentle way back down to the land's own height.
        double before = 0;
        for (double g = 0; g < 200; g += 0.5) {
            double y = g + 45 * SeaCliffs.face(g, 0.3) * SeaCliffs.top(g, 45);
            assertTrue(y >= before - 0.5, "a pit behind the cliff at " + g);
            before = y;
        }
        assertEquals(1, SeaCliffs.face(3, 0.3), 1e-9);
        assertEquals(0, SeaCliffs.top(140, 45), 1e-9);
    }

    /** On a square of real coast: what is lifted lies away from rivers and lakes, and most of the coast is as it was. */
    @Test
    void keepsOffRiversAndLakes() {
        ColumnSampler cs = new ColumnSampler(new RiverScan.Source(42, null));
        ColumnSampler.Column c = new ColumnSampler.Column();
        int lifted = 0;
        for (int z = -2040; z < 2048; z += 12) for (int x = -2040; x < 2048; x += 12) {
            cs.sampleCore(x, z, c);
            if (c.seaCliff == 0) continue;
            lifted++;
            assertTrue(!c.river && !c.lake && cs.edgeForTests() >= SeaCliffs.RIVER_LO, "lifted beside a river at " + x + "," + z);
            assertTrue(c.seaCliff <= SeaCliffs.MOST, "lift " + c.seaCliff);
        }
        assertTrue(lifted < 341 * 341 / 10, lifted + " columns lifted");
    }
}
