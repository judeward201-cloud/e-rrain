package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * G1.9.18: a lake whose drawn area reached over a lower region river beside it stood 3-5 blocks above the river's water
 * (seed 8675309, lake 220 beside river 215 near (1415,7622); 363 vs 359 near (-221,6919)). The lake now stops at a
 * bank rising from the river.
 */
@Tag("slow")
class LakeBesideRiverTest {
    private static final RiverScan.Source S8675309 = RiverScan.Source.shared(8675309L);

    @Test
    void noLakeStepsOverLowRiver() throws Exception {
        RiverScan.Stats a = RiverScan.scan(S8675309, 1280, 7500, 1530, 8130, null, false);
        assertEquals(0, a.steps3(), "steps >=3 near (1415,7622): " + a);
        assertEquals(0, a.above2(), "water above its bank: " + a);
        RiverScan.Stats b = RiverScan.scan(S8675309, -350, 6800, 100, 7100, null, false);
        assertEquals(0, b.steps3(), "steps >=3 near (-221,6919): " + b);
        assertEquals(0, b.above2(), "water above its bank: " + b);
    }
}
