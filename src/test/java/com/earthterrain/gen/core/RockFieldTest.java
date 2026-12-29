package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** G1.9.9: rock types, how hard they are and the cliffs they make. */
class RockFieldTest {
    static final long[] SEEDS = {8675309L, 42L, 12345L, 7L};

    static WorldNoise noise(long seed) {
        return new WorldNoise(seed, GenSettings.DEFAULT);
    }

    /** The same rock, height and cliff whatever was asked before (chunks and regions come in any order). */
    @Test
    void sameInAnyOrder() {
        for (long seed : SEEDS) {
            WorldNoise wn = noise(seed);
            RockField shared = new RockField(wn);
            Random r = new Random(seed);
            for (int k = 0; k < 400; k++) {
                int x = r.nextInt(400) - 200 + (k % 5) * 7000, z = r.nextInt(400) - 200, y = r.nextInt(900) - 300;
                double h = r.nextDouble() * 600;
                RockField fresh = new RockField(wn);
                fresh.column(x, z);
                shared.column(x, z);
                assertEquals(fresh.rock(y), shared.rock(y));
                assertEquals(fresh.worn(h), shared.worn(h), 0);
                assertEquals(fresh.cliff(h, 1, new double[1]), shared.cliff(h, 1, new double[1]), 0);
            }
        }
    }

    /** Wear makes hard beds steep and soft ones gentle, exactly where that rock lies. */
    @Test
    void cliffsAreInTheHardBeds() {
        double[] steep = new double[6];
        int[] n = new int[6];
        for (long seed : SEEDS) {
            RockField rf = new RockField(noise(seed));
            Random r = new Random(seed);
            for (int k = 0; k < 1500; k++) {
                rf.column(r.nextInt(80000) - 40000, r.nextInt(80000) - 40000);
                for (double h = 60; h < 700; h += 7) {
                    double a = rf.worn(h), b = rf.worn(h + 2);
                    assertTrue(b > a, "wear turned a slope over");
                    int q = rf.rock((int) Math.floor(63 + (a + b) / 2));
                    steep[q] += (b - a) / 2;
                    n[q]++;
                }
            }
        }
        for (int q = 0; q < 6; q++) { assertTrue(n[q] > 1000, "rock " + q + ": " + n[q]); steep[q] /= n[q]; }
        String msg = java.util.Arrays.toString(steep);
        System.out.println("steepness by rock " + msg);
        assertTrue(steep[RockField.SHALE] < 0.85, msg);
        assertTrue(steep[RockField.CHALK] > steep[RockField.SHALE] && steep[RockField.LIMESTONE] > steep[RockField.CHALK], msg);
        assertTrue(steep[RockField.SANDSTONE] > 1.7 && steep[RockField.SANDSTONE] > steep[RockField.LIMESTONE], msg);
    }

    /** Hard and soft rock move ground up and down, not the land as a whole; the sea's edge stays where it is. */
    @Test
    void keepsTheLandAndTheCoast() {
        double sum = 0, cliffs = 0;
        int n = 0;
        for (long seed : SEEDS) {
            RockField rf = new RockField(noise(seed));
            Random r = new Random(seed);
            for (int k = 0; k < 4000; k++) {
                rf.column(r.nextInt(120000) - 60000, r.nextInt(120000) - 60000);
                assertEquals(-5, rf.worn(-5));
                for (double h = 0.5; h < 4; h += 0.5) assertTrue(rf.worn(h) > 0);
                double h = 50 + r.nextDouble() * 600;
                sum += rf.worn(h) - h;
                cliffs += rf.cliff(h, 1, new double[1]) - h;
                n++;
            }
        }
        System.out.printf("mean move: worn %.1f, cliffs %.1f%n", sum / n, cliffs / n);
        assertEquals(0, sum / n, 6);
        assertEquals(0, cliffs / n, 6);
    }

    /** G1.7.3.3: just above the sea, hard rock keeps its cliff shapes and soft rock does not; neither crosses the waterline. */
    @Test
    void hardCoastsKeepSeaCliffs() {
        double hard = 0, soft = 0;
        int nh = 0, ns = 0;
        double[] steep = new double[1];
        for (long seed : SEEDS) {
            RockField rf = new RockField(noise(seed));
            Random r = new Random(seed);
            for (int k = 0; k < 3000; k++) {
                rf.column(r.nextInt(200000) - 100000, r.nextInt(200000) - 100000);
                double h = 2 + r.nextDouble() * 6, c = rf.cliff(h, 1, steep), hd = rf.hardness(h);
                assertTrue(c > 0, "kept above the sea");
                double fade = rf.coastFade(h);
                if (hd >= RockField.SEA_CLIFF_HARD) { hard += fade; nh++; }
                else if (hd <= RockField.SEA_CLIFF_SOFT) { soft += fade; ns++; }
                assertTrue(rf.cliff(-h, 1, steep) <= -h + 1e-9, "sea floor not raised");
            }
        }
        assertTrue(nh > 50 && ns > 50, nh + " hard, " + ns + " soft");
        assertTrue(hard / nh > 0.5 && soft / ns < 0.05, "hard " + hard / nh + ", soft " + soft / ns);
    }

    /** The shelves' share changes with the rock (G1.9.24), but never so suddenly that the ground jumps at a bed's edge. */
    @Test
    void noJumpsBetweenBeds() {
        RockField rf = new RockField(new WorldNoise(8675309L, GenSettings.DEFAULT));
        double[] steep = new double[1];
        double worst = 0;
        for (int i = 0; i < 60; i++) {
            rf.column(i * 2311 - 60000, i * -1733 + 40000);
            double prev = Double.NaN;
            for (double h = 60; h < 700; h += 0.1) {
                double c = rf.cliff(h, RockField.DESERT_CLIFF, steep);
                if (h > 60) worst = Math.max(worst, Math.abs(c - prev));
                prev = c;
            }
        }
        assertTrue(worst < 0.6, "ground jumps " + worst + " blocks over 0.1 of height");
    }

    /** G1.9.30: deserts keep all ledges whatever the rock; elsewhere the rock type decides (G1.9.24). */
    @Test
    void desertsKeepLedgesOnEveryRock() {
        RockField rf = new RockField(new WorldNoise(-6733676438108740264L, GenSettings.DEFAULT));
        int none = 0;
        for (int i = 0; i < 2000; i++) {
            rf.column(i * 211 - 200000, i * 89);
            double elsewhere = rf.shelfWeight(150, 0);
            assertEquals(1, rf.shelfWeight(150, 1), 1e-9);
            assertEquals(elsewhere, rf.shelfWeight(150, 0.5), 1e-9, "beside deserts the rock still decides");
            if (elsewhere < 0.05) none++;
        }
        assertTrue(none > 100, "basement or volcanic columns: " + none);
    }
}
