package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Thin dams of land that cut a river off from water just behind them (G1.5.5.21). */
@Tag("slow")
class DamTest {
    /** Dams in a 500-block window around each spot (seed 42, found by {@link SpotFinder}, G1.9.12.1). */
    private static void check(SpotFinder.Kind kind, int limit) throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(42L);
        for (SpotFinder.Spot p : SpotFinder.atLeast(42L, kind, 2, 2)) {
            int x0 = p.x() - 250, z0 = p.z() - 250, x1 = p.x() + 250, z1 = p.z() + 250;
            var dams = DamScan.scan(src, x0, z0, x1, z1, null);
            int wet = DamScan.riverTenth; // every 10 blocks; a torrent is only 3-10 wide
            assertTrue(wet > 10, "no river near " + p + " (" + wet + " river columns)");
            assertTrue(dams.size() <= limit, dams.size() + " dams near " + p + ": " + dams);
        }
    }

    /** A wide lowland river whose ragged edge broke up into pools. Before: 17 dams. */
    @Test
    void wideRiverEdgeHoldsTogether() throws Exception {
        check(SpotFinder.RIVER, 2);
    }

    /** Land between the ponds of a floodplain is no dam (G1.5.5.2.5): 21 of the 23 strips counted here lie beside ponds. */
    @Test
    void floodplainPondsAreNoDams() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(8675309L);
        try {
            DamScan.PONDS = true;
            int all = DamScan.scan(src, 60416, 49920, 60916, 50420, null).size();
            DamScan.PONDS = false;
            int dams = DamScan.scan(src, 60416, 49920, 60916, 50420, null).size();
            assertTrue(all >= 10 && dams <= 4, all + " strips, " + dams + " without ponds");
        } finally {
            DamScan.PONDS = false;
        }
    }

    /** A steep plan river crossed by arcs of its own upstream bank. Before: 12 or more in this stretch. */
    @Test
    void riverIsNotCrossedByItsOwnBank() throws Exception {
        check(SpotFinder.STEEP_RIVER, 4);
    }

    /** Steep rivers (found by {@link SpotFinder}; the user spot (40019,38698) became sea with the plate map): stray bits of land across a steep river. Before: 72. */
    @Test
    void noStrayBitsInSteepRiver() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(8675309L);
        for (SpotFinder.Spot p : SpotFinder.atLeast(8675309L, SpotFinder.STEEP_RIVER, 3, 2)) {
            DamScan.scan(src, p.x() - 80, p.z() - 80, p.x() + 80, p.z() + 80, null);
            assertTrue(DamScan.last[0] <= 2, DamScan.last[0] + " bits near " + p);
        }
    }

    /** Rivers running into lakes (found by {@link SpotFinder}; the user spots became sea) meet them without a ledge. Before: 80 and 84 steps. */
    @Test
    void riversMeetTheirLakeLevel() throws Exception {
        RiverScan.Source src = RiverScan.Source.shared(8675309L);
        for (SpotFinder.Spot p : SpotFinder.atLeast(8675309L, SpotFinder.RIVER_INTO_LAKE, 3, 2)) {
            DamScan.scan(src, p.x() - 100, p.z() - 100, p.x() + 100, p.z() + 100, null);
            assertTrue(DamScan.last[0] + DamScan.last[1] <= 2, "near " + p + ": " + DamScan.last[1] + " steps");
            // At the mouth only: a steep stream further up falls two blocks at a time by itself (31 at (3381,7229), 45 blocks
            // above its lake).
            assertTrue(DamScan.last[3] <= 5, DamScan.last[3] + " two-block steps at the mouth near " + p);
        }
    }

}
