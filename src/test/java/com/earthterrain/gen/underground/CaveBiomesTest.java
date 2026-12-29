package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.underground.CaveBiomes.Kind;
import org.junit.jupiter.api.Test;

class CaveBiomesTest {
    private final CaveBiomes cb = new CaveBiomes(42);

    @Test
    void neverNearTheGround() {
        for (int x = -4000; x < 4000; x += 37)
            for (int z = -4000; z < 4000; z += 41)
                for (int y = 100 - CaveBiomes.COVER + 1; y <= 100; y += 4) assertEquals(Kind.NONE, cb.at(x, y, z, 100));
    }

    @Test
    void depthBands() {
        int[] n = new int[4], deep = new int[4];
        for (int x = -6000; x < 6000; x += 53)
            for (int z = -6000; z < 6000; z += 59) {
                n[cb.at(x, -100, z, 80).ordinal()]++;
                deep[cb.at(x, -400, z, 80).ordinal()]++;
            }
        double tot = n[0] + n[1] + n[2] + n[3];
        assertEquals(0, n[Kind.DEEP_DARK.ordinal()]);
        assertEquals(0, deep[Kind.LUSH.ordinal()] + deep[Kind.DRIPSTONE.ordinal()]);
        for (Kind k : new Kind[] {Kind.LUSH, Kind.DRIPSTONE}) {
            double s = n[k.ordinal()] / tot;
            assertTrue(s > 0.03 && s < 0.25, k + " share " + s);
        }
        double s = deep[Kind.DEEP_DARK.ordinal()] / tot;
        assertTrue(s > 0.05 && s < 0.35, "deep dark share " + s);
    }

    @Test
    void sameSeedSameAnswer() {
        CaveBiomes other = new CaveBiomes(42);
        for (int x = 0; x < 3000; x += 97) assertEquals(cb.at(x, -120, x * 3, 90), other.at(x, -120, x * 3, 90));
    }
}
