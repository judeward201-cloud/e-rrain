package com.earthterrain.gen.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.6.4: the ground meets a house's floor and is its own again a few blocks away, without steps or trenches. */
class StructurePadsTest {
    /** A slope of 1 in 2. */
    private static int slope(int x) {
        return 100 + Math.floorDiv(x, 2);
    }

    @Test
    void terraceOnASlope() {
        StructurePads p = new StructurePads();
        p.add(0, 0, 10, 10, 102);
        for (int z = 0; z <= 10; z++) for (int x = 0; x <= 10; x++) assertEquals(102, p.ground(x, z, slope(x)));
        for (int x = -40; x <= 50; x++) {
            int g = p.ground(x, 5, slope(x));
            if (x < -StructurePads.REACH || x > 10 + StructurePads.REACH) assertEquals(slope(x), g, "own ground at " + x);
            assertTrue(Math.abs(p.ground(x + 1, 5, slope(x + 1)) - g) <= 2, "step at " + x);
        }
    }

    @Test
    void neverMovesTheGroundFar() {
        StructurePads p = new StructurePads();
        p.add(0, 0, 10, 10, 200);
        p.add(12, 0, 20, 10, 60);
        for (int x = -20; x < 40; x++) assertTrue(Math.abs(p.ground(x, 5, 100) - 100) <= StructurePads.MOST);
    }

    @Test
    void neighboursKeepTheirOwnFloors() {
        StructurePads p = new StructurePads();
        p.add(0, 0, 8, 8, 100);
        p.add(14, 0, 22, 8, 104);
        assertEquals(100, p.ground(2, 4, 102));
        assertEquals(104, p.ground(20, 4, 102));
        int between = p.ground(11, 4, 102);
        assertTrue(between >= 100 && between <= 104);
    }

    @Test
    void manyPieces() {
        StructurePads p = new StructurePads();
        for (int i = 0; i < 100; i++) p.add(i * 30, 0, i * 30 + 8, 8, 100 + i % 5);
        for (int i = 0; i < 100; i++) assertEquals(100 + i % 5, p.ground(i * 30 + 4, 4, 102));
    }
}
