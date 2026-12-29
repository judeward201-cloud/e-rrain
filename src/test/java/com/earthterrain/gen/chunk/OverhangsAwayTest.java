package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** G1.9.8: where overhangs stay away: gentle ground, and over water. Shares no regions with {@link OverhangsTest}, so another worker can take it (G5.4.21). */
@Tag("slow")
class OverhangsAwayTest {
    @Test
    void noneOnGentleGround() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(42));
        ColumnSampler.Column c = new ColumnSampler.Column();
        int gentle = 0, step = 29, square = 16 * step;
        // Square by square, so the coast worked out for one row still serves the next (G5.4.21).
        for (int z0 = 0; z0 < 4000; z0 += square) for (int x0 = -4000; x0 < 4000; x0 += square)
        for (int z = z0; z < Math.min(4000, z0 + square); z += step) for (int x = x0; x < Math.min(4000, x0 + square); x += step) {
            cs.sample(x, z, c);
            if (c.slope >= 0.3 || c.waterTop != Integer.MIN_VALUE) continue;
            gentle++;
            assertFalse(c.lip == 1, "rock lip on gentle ground at " + x + "," + z);
        }
        assertTrue(gentle > 3000, "only " + gentle);
    }

    /** Lips beside water stay low: no more walls of 5+ over it than without them. */
    @Test
    void noWallsOverWater() throws Exception {
        RiverScan.Source src = new RiverScan.Source(42, null);
        // The one place of the five there were (G5.4.26) where the rule matters: without it 15 such walls.
        int[] wet = new int[2];
        try {
            for (int on = 0; on < 2; on++) {
                Overhangs.ENABLED = on == 1;
                wet[on] = RiverScan.scan(src, 1280, -32600, 1500, -32280, null).wetWalls();
            }
        } finally {
            Overhangs.ENABLED = true;
        }
        System.err.println("OVERHANGS walls of 5+ over water without, with: " + wet[0] + ", " + wet[1]);
        assertTrue(wet[1] <= wet[0], wet[0] + " -> " + wet[1]);
    }
}
