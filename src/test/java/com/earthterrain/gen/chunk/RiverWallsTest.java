package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Block columns next to rivers, sampled as chunk filling does (seed 8675309): no sheer walls where river shaping
 * ends, and no water standing above its banks. Spots moved 2026-12-17 to where each case still occurs (G1.5.5.20): four
 * of the six tests looked at places that no longer had any water.
 */
// Slow (10-50 s): left out of plain `gradlew test`; runs in testChunk, testAll and with -Pslow.
@org.junit.jupiter.api.Tag("slow")
class RiverWallsTest {
    private static final RiverScan.Source SRC = RiverScan.Source.shared(8675309L);

    private static final long SEED = 8675309L;

    /** Scans a window of {@code r} blocks around each of up to 3 spots (at least 2) of {@code kind} (G1.9.12.1). */
    private static java.util.List<RiverScan.Stats> scans(SpotFinder.Kind kind, int r, boolean relief) throws Exception {
        java.util.List<RiverScan.Stats> l = new java.util.ArrayList<>();
        for (SpotFinder.Spot p : SpotFinder.atLeast(SEED, kind, 3, 2))
            l.add(RiverScan.scan(SRC, p.x() - r, p.z() - r, p.x() + r, p.z() + r, null, relief));
        return l;
    }

    @Test
    void tributaryKeepsItsValleyDownToTheSea() throws Exception {
        // A stream solved down to a sea mouth below sea level used to stop dead 60 blocks inland: a 37-block wall.
        for (RiverScan.Stats s : scans(SpotFinder.RIVER_MOUTH, 35, true)) {
            assertTrue(s.maxWall() <= 6, "wall " + s.maxWall());
            assertEquals(0, s.above2(), "above its bank at " + s.maxAboveX() + "," + s.maxAboveZ());
        }
    }

    @Test
    void dryLakeRimGivesWayToARiverFarBelow() throws Exception {
        // A dry upper-lake rim inside a river channel 21 blocks lower used to stand as a 22-block wall over it.
        for (RiverScan.Stats s : scans(SpotFinder.RIVER_INTO_LAKE, 24, true)) {
            assertTrue(s.maxWall() <= 6, "wall " + s.maxWall());
            assertEquals(0, s.above2(), "above its bank at " + s.maxAboveX() + "," + s.maxAboveZ());
        }
    }

    @Test
    void lakeRimsHoldTheWater() throws Exception {
        // Just outside the cells a lake is drawn in, ground below the lake (shallow edge cells, fine detail on a steep
        // rim) used to leave the lake standing 2-5 blocks above the dry ground beside it.
        for (RiverScan.Stats s : scans(SpotFinder.LAKE_SHORE, 48, true))
            assertEquals(0, s.above2(), "lake above its rim at " + s.maxAboveX() + "," + s.maxAboveZ());
    }

    @Test
    void wideRiverCoversASmallLakeItCrosses() throws Exception {
        // A one-cell lake 6 blocks below an 88-block-wide river used to be a hole in the river, the river water
        // standing 5-6 blocks above the lake's dry edge.
        for (RiverScan.Stats s : scans(SpotFinder.RIVER_INTO_LAKE, 48, true))
            assertEquals(0, s.above2(), "river above its bank at " + s.maxAboveX() + "," + s.maxAboveZ());
    }

    @Test
    void upperValleySidesAreNotJaggedByBankRaggedness() throws Exception {
        // Ragged-edge noise applied far up the valley side used to make 6-10 block steps along the slope.
        // Without small relief: its ledge risers (G1.9.7) are intended 2-4 block steps and would count as walls here.
        for (RiverScan.Stats s : scans(SpotFinder.RIVER, 45, false)) {
            assertTrue(s.maxWall() <= 6, "wall " + s.maxWall());
            assertTrue(s.walls() <= 10, "walls " + s.walls());
        }
    }

}
