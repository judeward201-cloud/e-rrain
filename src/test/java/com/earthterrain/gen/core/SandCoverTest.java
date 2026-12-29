package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

/** G1.9.23: sandstone shows only in deserts; elsewhere it starts below what a face of that slope exposes. */
class SandCoverTest {
    @Test void desertKeepsSandstone() {
        assertEquals(0, RockField.sandCover(true, 2.0));
    }

    @Test void elsewhereCoveredDeeperOnSteepFaces() {
        assertTrue(RockField.sandCover(false, 0) >= 4);
        assertTrue(RockField.sandCover(false, 2) >= 1 + 2 * 2);
        assertEquals(16, RockField.sandCover(false, 9));
    }
}
