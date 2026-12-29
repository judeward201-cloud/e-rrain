package com.earthterrain.gen.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.WorldNoise;
import org.junit.jupiter.api.Test;

/** G1.9.35: a rock lip needs a hard layer on a softer one, and reaches further the more there is to wear back. */
class OverhangLayersTest {
    @Test
    void contactsAreHardOnSoftAndNeverInUniformRock() {
        RockField rocks = new RockField(new WorldNoise(42, GenSettings.DEFAULT));
        int found = 0, basement = 0;
        for (int k = 0; k < 4000; k++) {
            rocks.column(k * 937 % 40000 - 20000, k * 613 % 40000 - 20000);
            int y = 70 + k * 31 % 500, at = Overhangs.contact(rocks, y - 9, y + 9, y);
            boolean uniform = true;
            double most = 0;
            for (int q = y - 10; q <= y + 9; q++) uniform &= rocks.rock(q) == RockField.BASEMENT;
            for (int q = y - 9; q <= y + 9; q++) most = Math.max(most, rocks.undercut(q));
            if (uniform) { basement++; assertEquals(Integer.MIN_VALUE, at, "contact inside basement"); }
            if (at == Integer.MIN_VALUE) { assertTrue(most < Overhangs.STEP, "missed a step of " + most); continue; }
            found++;
            assertTrue(at >= y - 9 && at <= y + 9);
            assertTrue(rocks.blockHardness(at) - rocks.blockHardness(at - 1) >= Overhangs.STEP - 1e-6, "not hard on soft");
            assertEquals(most, rocks.undercut(at), 1e-6, "not the strongest contact");
        }
        assertTrue(found > 300 && basement > 100, found + " contacts, " + basement + " in basement");
    }

    @Test
    void reachGrowsWithHardnessSlopeAndErosion() {
        assertEquals(0, Overhangs.reach(0.2, 2, 100), "soft on soft");
        assertEquals(0, Overhangs.reach(1, 0.8, 100), "gentle");
        double r = Overhangs.reach(0.6, 1.3, 30);
        assertTrue(r > 1 && Overhangs.reach(1, 1.3, 30) > r && Overhangs.reach(0.6, 1.7, 30) > r && Overhangs.reach(0.6, 1.3, 70) > r);
    }
}
