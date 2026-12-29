package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.6.1.10: spots where caves could come within 8 blocks of a bed, found with {@link GuardScan}. */
@Tag("slow")
class WaterGuardSpotsTest {
    private static void check(long seed, int x, int z) {
        RiverScan.Source src = RiverScan.Source.shared(seed);
        for (boolean ground : new boolean[]{true, false}) {
            GuardScan.Result r = GuardScan.check(src, Math.floorDiv(x, 16) * 16 - 16, Math.floorDiv(z, 16) * 16 - 16, 48, ground);
            assertTrue(r.wet() > 0, "no water near " + x + "," + z + ": move the test");
            assertEquals(0, r.close(), "seed " + seed + ", ground rule " + ground + ": " + r);
        }
    }

    /** The bed of a steep river drops 5 blocks between two looked-at blocks: 7 blocks were left, with both rules. Spots by {@link SpotFinder} (G1.9.12.1). */
    @Test
    void steepGorgeBed() {
        for (SpotFinder.Spot p : SpotFinder.atLeast(8675309L, SpotFinder.DAM_CANDIDATE, 3, 2)) check(8675309L, p.x(), p.z());
    }

    /** Tips of rivers and puddles between looked-at blocks: where the ground rule is lifted, caves could open into them. */
    @Test
    void smallTipsOfWater() {
        for (long seed : new long[] {42L, 8675309L}) {
            for (SpotFinder.Spot p : SpotFinder.atLeast(seed, SpotFinder.LAKE_SHORE, 2, 1)) check(seed, p.x(), p.z());
            for (SpotFinder.Spot p : SpotFinder.atLeast(seed, SpotFinder.RIVER, 2, 1)) check(seed, p.x(), p.z());
        }
    }

}
