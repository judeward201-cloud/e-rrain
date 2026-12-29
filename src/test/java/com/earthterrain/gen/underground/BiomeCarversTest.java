package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class BiomeCarversTest {
    private static final OreHeights H = new OreHeights(-512, 2032);
    private static final int TRIES = (int) Math.ceil(H.maxStretch());

    /** Every vanilla layer, tried TRIES times, gives about one start per world layer: vanilla's density per block. */
    @Test
    void sameStartsPerWorldLayerAsVanilla() {
        Random r0 = new Random(1); java.util.function.DoubleSupplier r = r0::nextDouble;
        int[] count = new int[2544];
        int rounds = 400;
        for (int k = 0; k < rounds; k++) {
            for (int v = -64; v < 320; v++) {
                for (int t = 0; t < TRIES; t++) {
                    int y = H.fittedStart(TRIES, -1_000_000, v, r);
                    if (y > -1000) count[y + 512]++;
                }
            }
        }
        // Per world layer, starts per round should be ~1 in each zone.
        for (int[] band : new int[][] {{-500, -100}, {5, 60}, {100, 1900}}) {
            long sum = 0;
            for (int y = band[0]; y < band[1]; y++) sum += count[y + 512];
            double perLayer = sum / (double) rounds / (band[1] - band[0]);
            assertEquals(1.0, perLayer, 0.05, "band " + band[0]);
        }
    }

    @Test
    void seaAndFloorLineUp() {
        Random r0 = new Random(2); java.util.function.DoubleSupplier r = r0::nextDouble;
        for (int i = 0; i < 1000; i++) {
            int y = H.fittedStart(TRIES, -1_000_000, 30, r);
            assertTrue(y == -1_000_000 || y == 30);
        }
    }
}
