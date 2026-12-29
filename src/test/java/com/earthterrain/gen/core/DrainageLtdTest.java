package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** G1.5.5.7: receivers follow the true slope direction, so rivers on an even slope don't lock onto an axis. */
class DrainageLtdTest {
    @Test
    void flowOnATiltedPlaneFollowsTheSlope() {
        // Plane falling toward +x and a little +z (20 degrees off the x axis). Plain D8 walks straight along x and ends
        // ~tan(20)*60 = 22 cells off the true line; D8-LTD stays within a couple of cells.
        int n = 100;
        double a = Math.toRadians(20), ux = Math.cos(a), uz = Math.sin(a);
        float[] h = new float[n * n];
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) h[j * n + i] = (float) (500 - 3 * (i * ux + j * uz));
        Drainage d = Drainage.compute(h, n);
        int c = 20 * n + 5, steps = 0;
        double maxOff = 0;
        while (d.receiver[c] >= 0 && steps < 80) {
            c = d.receiver[c];
            steps++;
            double dx = c % n - 5, dz = c / n - 20;
            maxOff = Math.max(maxOff, Math.abs(ux * dz - uz * dx));
        }
        assertTrue(steps > 40, "path too short: " + steps);
        assertTrue(maxOff < 2.5, "path strays " + maxOff + " cells from the slope direction");
    }

    @Test
    void noCyclesAndReceiversAreLower() {
        WorldNoise wn = new WorldNoise(8675309L, GenSettings.DEFAULT);
        RegionMaps m = RegionPipeline.generate(wn, GenSettings.DEFAULT, 0, 0);
        Drainage d = Drainage.compute(m.height, m.n);
        for (int c = 0; c < d.receiver.length; c++) {
            int r = d.receiver[c];
            if (r >= 0) assertTrue(d.filled[r] < d.filled[c], "receiver not lower at " + c);
        }
    }
}
