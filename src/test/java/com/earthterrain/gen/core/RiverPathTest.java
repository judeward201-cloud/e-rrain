package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** River paths follow the ground: valley-floor nodes, shared nodes, width limited by the valley floor, sea level. */
class RiverPathTest {
    private static final WorldNoise WN = new WorldNoise(42L, GenSettings.DEFAULT);

    @Test
    void floorWidthIsNarrowInAVAndWideOnAPlain() {
        // River along z; a V valley whose sides rise 1 block per block.
        Rivers.Ground v = (x, z) -> Math.abs(x);
        double narrow = Rivers.valleyFloorHalfWidth(v, 0, 0, 0, 1);
        assertTrue(narrow >= 4 && narrow <= 8, "V valley floor half-width " + narrow);
        Rivers.Ground plain = (x, z) -> 0.01 * z;
        assertTrue(Rivers.valleyFloorHalfWidth(plain, 0, 0, 0, 1) >= 80, "plain should be wide");
    }

    @Test
    void nodeMovesToTheValleyFloor() {
        // The valley floor runs along x = 8; a node starting at x = 0 moves onto it.
        Rivers.Ground g = (x, z) -> 2 * Math.abs(x - 8) + 0.1 * z;
        double[] n = Rivers.valleyNode(g, 0, 0);
        assertEquals(8, n[0], 2.5, "node x");
    }

    @Test
    void joiningEdgesShareTheirNode() {
        // Edge a->b ends exactly where edge b->c starts, whatever the ground, so river pieces meet without a gap.
        Rivers.Ground g = (x, z) -> 40 + 15 * WN.surface.noise(x / 70.0, z / 70.0) - 0.2 * x;
        double[] ab = Rivers.valleyPath(g, WN, 0, 0, 32, 32, 4);
        double[] bc = Rivers.valleyPath(g, WN, 32, 32, 64, 32, 4);
        assertArrayEquals(new double[]{ab[8], ab[9]}, new double[]{bc[0], bc[1]}, 1e-9);
    }

    @Test
    void pathStaysOnTheFloorOfASteepValley() {
        // Steep V valley along x = 8 descending toward +z: every point of a path along it stays near the floor.
        Rivers.Ground g = (x, z) -> 3 * Math.abs(x - 8) - 0.5 * z + 500;
        double[] p = Rivers.valleyPath(g, WN, 8, 0, 8, 32, 4);
        for (int k = 0; k <= 4; k++) assertEquals(8, p[2 * k], 6, "point " + k + " x");
    }
}
