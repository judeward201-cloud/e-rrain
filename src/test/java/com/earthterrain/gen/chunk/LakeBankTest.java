package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Banks and rivers at lakes, counted by {@link LakeBankDiag}. */
@Tag("slow")
class LakeBankTest {
    /**
     * G1.9.31: the bank inside a lake's drawn area sloped down to a lower river, the rim just outside it still stood at
     * the lake's level: a dry wall of 8-11 blocks (first seen near seed 42 (-276,4437)). Both are one slope now. The lake of this
     * test went or weakened four times as the terrain changed, so it counts the faces without the rule too: if that fails, look for
     * another lake with {@link LakeWallSearch}. Here a lake runs along a river 9 below it.
     */
    @Test
    void noDryWallBesideLake() {
        RiverScan.Source src = RiverScan.Source.shared(8675309L);
        int[] n = LakeBankDiag.scan(src, 46832, 55152, 47184, 55376, false, 4);
        assertTrue(n[3] > 1000, "the lake is still there");
        assertEquals(0, n[0], "dry faces of 5+ blocks beside the lake");
        int without = LakeBankDiag.scan(src, 46832, 55152, 47184, 55376, false, 0, false)[0];
        assertTrue(without >= 15, "this lake no longer shows what the rule does: " + without + " faces without it");
    }

    /**
     * G1.5.5.29: a lake with its outlet over a region border leaves at the lake's level. The lake this was found at (seed
     * -2581685313789953974 (11510,-20)) stood where plan rivers used to end at a tile edge and is gone since G1.5.5.30. This one
     * comes out the same without {@code addOutletBeyond}: no lake is known now whose outlet only the region beyond has (see {@link LakeRulesTest}).
     */
    @Test
    void outletOverARegionBorderLeavesAtTheLake() {
        int[] n = LakeBankDiag.scan(RiverScan.Source.shared(42L), 16240, 2840, 16480, 3080, false, 4);
        assertTrue(n[3] > 3000, "the lake is still there");
        assertEquals(0, n[0], "dry faces of 5+ blocks beside the lake");
        assertEquals(0, n[1], "river columns with lake water 2+ blocks higher within 8 blocks");
        assertEquals(0, n[2], "river water right beside lake water 2+ higher");
    }

    /**
     * G1.5.5.28 (user screenshot): a dry wall of up to 20 blocks between a plan river and a lake below it. The river was held
     * up because its plan part ended at the tile edge; it runs on over it now (G1.5.5.30), and there is no lake or wall there.
     */
    @Test
    void riverRunsOnWhereTheLakeWallStood() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(-2581685313789953974L);
        assertEquals(0, RiverScan.scan(src, 11360, -340, 11660, 80, null, false).steps2());
        assertEquals(0, LakeBankDiag.scan(src, 11360, -340, 11660, 80, false, 4)[0], "dry faces of 5+ blocks beside a lake");
    }

    /** A plan river 4 blocks above a lake beside it: no dry wall between them. */
    @Test
    void planRiverAboveALake() {
        int[] n = LakeBankDiag.scan(RiverScan.Source.shared(12345L), 5700, 23600, 5980, 23860, false, 4);
        assertTrue(n[3] > 3000, "the lake is still there");
        assertEquals(0, n[0], "dry faces of 5+ blocks beside the lake");
    }

    /**
     * G1.5.5.19: a river whose ground dipped once just before a lake stayed 5 blocks below it all the way through, as
     * pools beside the lake's edge (river 215, lake 220 near (1391,7582); 361 and 363 near (-308,6778)).
     */
    @Test
    void riversRunIntoTheLakeNotBesideIt() {
        RiverScan.Source src = RiverScan.Source.shared(8675309L);
        for (int[] a : new int[][] {{1280, 7540, 1500, 8040}, {-450, 6720, 0, 6950}}) {
            int[] n = LakeBankDiag.scan(src, a[0], a[1], a[2], a[3], false, 4);
            assertTrue(n[3] > 0, "the lake is still there");
            assertEquals(0, n[1], "river columns with lake water 2+ blocks higher within 8 blocks, near " + a[0] + "," + a[1]);
        }
    }

    /** The outlet of a lake held up that way comes down one block at a time: its level wavered round two below the lake (17 steps). */
    @Test
    void outletLeavesWithoutTwoBlockSteps() throws Exception {
        assertEquals(0, RiverScan.scan(RiverScan.Source.shared(8675309L), 4188, 7548, 4388, 7748, null, false).steps2());
    }
}
