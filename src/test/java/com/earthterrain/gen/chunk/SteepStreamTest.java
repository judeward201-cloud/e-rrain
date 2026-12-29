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
}
