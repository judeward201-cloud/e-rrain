package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.9.7.1: bumps and ledges of a few blocks, none at water, without jumps and without moving the ground overall. */
class SmallReliefTest {
    static final WorldNoise WN = new WorldNoise(8675309L, GenSettings.DEFAULT);

    @Test
    void noneAtWaterOrLowCoast() {
        for (int i = 0; i < 2000; i++) {
            double x = i * 37.3, z = i * -91.7;
            assertEquals(50.25, SmallRelief.apply(WN, x, z, 50.25, 0.9, 0, new double[1]));
            assertEquals(1.4, SmallRelief.apply(WN, x, z, 1.4, 0.1, 1, new double[1]));
        }
    }

    /** {mean change, sd, largest change, largest step per block beyond the slope, share of ground steeper than twice the slope}. */
    static double[] ramp(double slope) {
        return ramp(slope, 0);
    }

    static double[] ramp(double slope, double desert) {
        double sum = 0, sq = 0, max = 0, jump = 0;
        int n = 0, steep = 0;
        double[] riser = new double[1];
        for (int l = 0; l < 60; l++) {
            double z = l * 811.0, prev = Double.NaN;
            for (int i = 0; i < 1500; i++) {
                double x = l * 1301.0 + i, h = 40 + slope * i, v = SmallRelief.apply(WN, x, z, h, slope, 1, 1, desert, riser), d = v - h;
                sum += d; sq += d * d; n++;
                max = Math.max(max, Math.abs(d));
                if (i > 0) {
                    jump = Math.max(jump, Math.abs(v - prev - slope));
                    if (v - prev > 2 * slope + 0.3) steep++;
                }
                prev = v;
            }
        }
        return new double[]{sum / n, Math.sqrt(sq / n), max, jump, (double) steep / n};
    }

    @Test
    void flatGroundGetsLowBumps() {
        double[] r = ramp(0.02);
        String m = java.util.Arrays.toString(r);
        System.out.println("flat " + m);
        assertTrue(Math.abs(r[0]) < 0.1, "mean " + m);
        assertTrue(r[1] > 0.2 && r[1] < 0.8, "sd " + m);
        assertTrue(r[2] > 1 && r[2] < 2.5, "max " + m);
        assertTrue(r[3] < 1, "walkable: no step over a block " + m);
    }

    @Test
    void slopesGetLedges() {
        double[] r = ramp(0.9);
        String m = java.util.Arrays.toString(r);
        System.out.println("slope " + m);
        assertTrue(Math.abs(r[0]) < 0.2, "mean " + m);
        assertTrue(r[2] > 3 && r[2] < 8, "max " + m);
        assertTrue(r[3] < 8, "a riser is a few blocks high " + m);
        assertTrue(r[4] > 0.002 && r[4] < 0.05, "ledge risers in few places only (G1.9.21: rough patches only) " + m);
    }

    /** Terrain batch 5: desert escarpments keep their rows of ledges and rock benches, and fade to the rest without an edge. */
    @Test
    void desertsKeepTheirLedges() {
        double[] r = ramp(0.9, 1);
        String m = java.util.Arrays.toString(r);
        System.out.println("desert " + m);
        assertTrue(r[4] > 2.5 * ramp(0.9)[4], "desert ledges are common " + m);
        assertEquals(1, RockField.desert(0.58, 0.18));
        assertEquals(0, RockField.desert(0.8, 0.3));
        assertEquals(0, RockField.desert(0.4, 0.1));
        assertTrue(RockField.cliffShare(0.6, 1) > 2 * RockField.cliffShare(0.6, 0));
    }
}
