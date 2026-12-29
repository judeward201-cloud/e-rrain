package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Base terrain at world scale: real seas, ocean depths within the agreed range, on several seeds. */
class OceanGeographyTest {
    private static double[] stats(long seed) {
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise wn = new WorldNoise(seed, s);
        int n = 0, sea = 0, deep = 0, shelf = 0;
        double min = 0;
        for (int j = -200; j < 200; j++) {
            for (int i = -200; i < 200; i++) {
                double h = Terrain.heightAt(wn, s, i * 500.0 + 37, j * 500.0 + 11, 0);
                n++;
                if (h <= 0) sea++;
                if (h < -110) deep++;
                if (h <= 0 && h > -40) shelf++;
                min = Math.min(min, h);
            }
        }
        return new double[]{(double) sea / n, (double) deep / n, (double) shelf / n, min};
    }

    @Test
    void seasAndDepthsOnSeveralSeeds() {
        for (long seed : new long[]{8675309L, 1L, 42L, -987654321L}) {
            double[] st = stats(seed);
            System.out.printf("seed %d: sea %.2f deep %.2f shelf %.3f min %.0f%n", seed, st[0], st[1], st[2], st[3]);
            assertTrue(st[0] > 0.25 && st[0] < 0.6, "sea share " + st[0]);
            assertTrue(st[1] > 0.05, "deep ocean share " + st[1]);
            assertTrue(st[2] > 0.005, "shelf share " + st[2]);
            assertTrue(st[3] > -300, "deepest " + st[3]);
        }
    }

    @Test
    void seaFloorIsDeterministicAndMostlyGentle() {
        GenSettings s = GenSettings.DEFAULT;
        WorldNoise a = new WorldNoise(8675309L, s), b = new WorldNoise(8675309L, s);
        int n = 0, steep = 0;
        double maxSlope = 0;
        for (int line = 0; line < 40; line++) {
            double z = -100_000 + line * 5003, prev = Double.NaN;
            for (double x = -100_000; x < 100_000; x += 16) {
                double h = Terrain.heightAt(a, s, x, z, 0);
                if (line % 7 == 0) assertTrue(h == Terrain.heightAt(b, s, x, z, 0));
                if (!Double.isNaN(prev) && h < -20 && prev < -20) {
                    n++;
                    double g = Math.abs(h - prev) / 16;
                    if (g >= 2) steep++;
                    maxSlope = Math.max(maxSlope, g);
                }
                prev = h;
            }
        }
        System.out.printf("sea floor: %d samples, steeper than 2:1 over 16 blocks %.4f, max %.2f per block%n", n, (double) steep / n, maxSlope);
        // Underwater scarps exist where the continent value changes fast, but the floor is mostly gentle.
        assertTrue((double) steep / n < 0.005, "steep share " + (double) steep / n);
        assertTrue(maxSlope < 8, "max slope " + maxSlope);
    }
}
