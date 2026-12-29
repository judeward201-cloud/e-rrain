package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import com.earthterrain.gen.core.GenSettings;
import com.earthterrain.gen.core.RockField;
import com.earthterrain.gen.core.WorldNoise;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** G1.9.9: ores follow the rock, but the world as a whole has as much of each as before. */
class OreKindTest {
    @Test
    void everyOreAveragesOne() {
        double[] share = new double[6];
        int n = 0;
        for (long seed = 1; seed <= 12; seed++) {
            RockField rf = new RockField(new WorldNoise(seed * 7919, GenSettings.DEFAULT));
            Random r = new Random(seed);
            for (int k = 0; k < 3000; k++) {
                rf.column(r.nextInt(400000) - 200000, r.nextInt(400000) - 200000);
                for (int y = -500; y < 200; y += 70) { share[rf.rock(y)]++; n++; }
            }
        }
        for (int q = 0; q < 6; q++) share[q] /= n;
        System.out.println("rock shares " + Arrays.toString(share));
        for (OreKind k : OreKind.values()) {
            double lo = 9, hi = 0, mean = 0;
            for (int q = 0; q < 6; q++) {
                double f = k.factor(q);
                lo = Math.min(lo, f);
                hi = Math.max(hi, f);
                mean += f * share[q];
            }
            assertTrue(lo > 0.3 && hi <= OreKind.MAX && hi > 1.2, k + " " + lo + ".." + hi);
            if (k != OreKind.EMERALD) assertEquals(1, mean, 0.06, k.name()); // emeralds: only in mountains
        }
    }
}
