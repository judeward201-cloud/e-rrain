package com.earthterrain.gen.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.underground.OreHeights;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** G1.6.4: when a structure sits well, and where one that doesn't goes. */
class StructureRulesTest {
    private static final int MIN_Y = -512;

    @Test
    void undergroundStructuresSinkBelowGroundAndSea() {
        assertEquals(0, StructureRules.sink(-30, -100, MIN_Y), "30 blocks of rock above it: stays");
        assertEquals(-28, StructureRules.sink(20, -100, MIN_Y), "20 blocks out of the ground");
        assertEquals(StructureRules.CANNOT, StructureRules.sink(20, -480, MIN_Y), "no room above the world's floor");
    }

    @Test
    void monumentsComeDownToADeepSeaFloor() {
        assertEquals(0, StructureRules.toSeaFloor(39, 25, 34), "vanilla's shallow sea: stays");
        int dy = StructureRules.toSeaFloor(39, -124, -120);
        assertEquals(-121, 39 + dy, "on the middle of the floor under it");
        assertEquals(StructureRules.CANNOT, StructureRules.toSeaFloor(39, -90, 5), "a steep slope");
    }

    @Test
    void startHeightsReachTheWholeDepth() {
        OreHeights h = new OreHeights(MIN_Y, 2032);
        int low = 0, high = -1000;
        for (int y = -64; y < 0; y++) for (double u = 0; u < 1; u += 0.1) {
            int at = StructureRules.startHeight(h, y, u);
            low = Math.min(low, at);
            high = Math.max(high, at);
        }
        assertEquals(MIN_Y, low);
        assertTrue(high > -9 && high < 0, "up to " + high);
        for (int y : new int[]{0, 40, 200, -200}) assertEquals(y, StructureRules.startHeight(h, y, 0.5), "not a height of vanilla's depths");
    }

    @Test
    void groundLevelEnough() {
        assertTrue(StructureRules.levelEnough(7, 7, true));
        assertFalse(StructureRules.levelEnough(8, 0, true));
        assertFalse(StructureRules.levelEnough(0, 5, false), "nothing evens out its ground");
        assertTrue(StructureRules.flatEnough(5, 9));
        assertFalse(StructureRules.flatEnough(9, 21));
        assertTrue(StructureRules.flatEnough(14, 60), "a mansion");
    }

    @Test
    void placesNearByAreAllDifferentAndNearestFirst() {
        for (int turn = -9; turn < 9; turn++) {
            Set<Long> seen = new HashSet<>();
            int last = 0;
            for (int[] p : StructureRules.nearby(3, turn)) {
                int r = Math.max(Math.abs(p[0]), Math.abs(p[1]));
                assertTrue(r >= last && r >= 1 && r <= 3);
                last = r;
                assertTrue(seen.add((long) p[0] << 32 ^ p[1] & 0xffffffffL));
            }
            assertEquals(24, seen.size());
        }
    }
}
