package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.5.5.15: structure pieces on river water are found, pieces on dry land or deep underground are not. */
class StructureWaterTest {
    @Test
    void piecesOnRiverWater() {
        ColumnSampler cs = new ColumnSampler(RiverScan.Source.shared(8675309L));
        ColumnSampler.Column c = new ColumnSampler.Column();
        // A river with dry land beside it, found by scanning: the fixed area lost its river in terrain batch 4 (G1.9.12).
        SpotFinder.Spot s = SpotFinder.atLeast(8675309L, SpotFinder.RIVER_SHORE, 1, 1).get(0);
        cs.prepareRivers(s.x() - 64, s.z() - 64, s.x() + 64, s.z() + 64);
        cs.sample(s.x(), s.z(), c);
        int[] wet = {s.x(), s.z(), c.waterTop}, dry = null;
        // Dry with the whole house: no water within 8 blocks.
        for (int z = s.z() - 48; z <= s.z() + 48 && dry == null; z += 6) for (int x = s.x() - 48; x <= s.x() + 48 && dry == null; x += 6) {
            boolean w = false;
            for (int dz = -8; dz <= 8; dz += 4) for (int dx = -8; dx <= 8; dx += 4) { cs.sample(x + dx, z + dz, c); w |= c.waterTop != Integer.MIN_VALUE; }
            cs.sample(x, z, c);
            if (!w) dry = new int[]{x, z, c.surfaceY};
        }
        assertTrue(dry != null, "no dry land beside the river at " + s);
        // A 9x9 house standing at the water surface.
        assertTrue(StructureWater.onWater(cs, wet[0] - 4, wet[2], wet[1] - 4, wet[0] + 4, wet[2] + 6, wet[1] + 4, c));
        // The same house far below (an ancient city room).
        assertFalse(StructureWater.onWater(cs, wet[0] - 4, -50, wet[1] - 4, wet[0] + 4, -40, wet[1] + 4, c));
        // On dry ground.
        assertFalse(StructureWater.onWater(cs, dry[0] - 4, dry[2] + 1, dry[1] - 4, dry[0] + 4, dry[2] + 7, dry[1] + 4, c));
    }
}
