package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Streams on the steep sides of fjords and gorges: narrow, without water walls or rims standing above the ground beside them. */
@Tag("slow")
class SteepStreamTest {
    /** G1.9.15.1: a stream 40 wide came down this fjord's side in bends, beside its own lower reach: 34 steps of 3-4. */
    @Test
    void streamDownAFjordSideHasNoWaterWalls() throws Exception {
        RiverScan.Stats s = RiverScan.scan(RiverScan.Source.shared(42), 1280, -32600, 1500, -32280, null, false);
        assertTrue(s.water() > 500, "no stream there: " + s);
        assertEquals(0, s.steps3(), s.toString());
        assertTrue(s.steps2() < 60, "was 350: " + s);
    }

    /** G1.9.15.7: pools as wide as the full river between two steep pieces ended in a rim 5 blocks above the ground; so did a narrow stream beside its valley floor.
     *  The second place has 31 steps of 3 and 3 walls without {@code RiverNetwork.WIDENING}; the old one, (3170,7260), has other ground since G1.9.37. */
    @Test
    void streamsDoNotStandAboveTheGroundBesideThem() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(8675309);
        for (int[] a : new int[][]{{2950, 7440, 3060, 7540}, {-22843, -18123, -22723, -18003}, {6260, 8440, 6380, 8530}}) {
            RiverScan.Stats s = RiverScan.scan(src, a[0], a[1], a[2], a[3], null, false);
            assertTrue(s.water() > 200, "no stream there: " + s);
            assertEquals(0, s.walls(), s.toString());
            assertEquals(0, s.steps3(), s.toString());
        }
    }

    /**
     * G1.9.40: the ground beside this stream falls faster than {@code Rivers.MAX_CUT} evens out: 5 steps of 3 and a wall of 5 before
     * the bed was cut deeper there ({@code Rivers.STEEPEST}). It is the old third place of the test above, a little wider.
     */
    @Test
    void streamDownAVerySteepSideFallsEvenly() throws Exception {
        RiverScan.Stats s = RiverScan.scan(RiverScan.Source.shared(8675309), 3130, 7260, 3290, 7400, null, false);
        assertTrue(s.water() > 200, "no stream there: " + s);
        assertEquals(0, s.walls(), s.toString());
        assertEquals(0, s.steps3(), s.toString());
    }

    /**
     * G1.5.5.37: three streams met within 30 blocks on a region border, one a stub of a single cell lying flat 20 blocks below the
     * others: 11 dry walls of 5-6 between their banks (batch 50). Batch 51 moved the western stream, so only the spot is watched here.
     */
    @Test
    void noWallsWhereStreamsMeetOnARegionBorder() throws Exception {
        RiverScan.Stats s = RiverScan.scan(RiverScan.Source.shared(42), 16320, 4440, 16464, 4584, null, false);
        assertTrue(s.water() > 200, "no stream there: " + s);
        assertEquals(0, s.walls(), s.toString());
        assertEquals(0, s.steps3(), s.toString());
    }

    /**
     * G1.9.41: a river leaving a lake over its dry edge was held at the lake's level for a whole cell, also past the edge of a hillside,
     * and then dropped 24 blocks over 7: 12, 9 and 2 steps of 3+ at these places without {@code RiverNetwork.LAKE_LETS_GO}.
     */
    @Test
    void riverLeavingALakeCutsIntoTheEdge() throws Exception {
        long[][] at = {{42, 23540, 11230, 23600, 11310}, {8675309, 37920, 61400, 37990, 61480}, {8675309, 42120, 57600, 42190, 57670}};
        for (long[] a : at) {
            RiverScan.Stats s = RiverScan.scan(RiverScan.Source.shared(a[0]), (int) a[1], (int) a[2], (int) a[3], (int) a[4], null, false);
            assertTrue(s.water() > 200, "no river there: " + s);
            assertEquals(0, s.steps3(), s.toString());
            assertEquals(0, s.above1(), s.toString());
        }
    }

    /**
     * G1.9.43: this hillside falls about 2.4 a block for over 100 blocks. Cut 24 deep everywhere ({@code Rivers.HOPELESS} out of reach) the stream was
     * as steep as before in a trench: 339 walls of 5+ instead of 152.
     */
    @Test
    void longSteepHillsideHasNoTrench() throws Exception {
        RiverScan.Stats s = RiverScan.scan(RiverScan.Source.shared(777), -23203, -21294, -23043, -21134, null, false);
        assertTrue(s.water() > 200, "no stream there: " + s);
        assertTrue(s.walls() < 200, s.toString());
        assertEquals(0, s.above2(), s.toString());
    }
}
