package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GulliesTest {
    final Simplex n = new Simplex(1234L);

    @Test
    void flatGroundGetsNothing() {
        for (int i = 0; i < 200; i++) assertEquals(0, Gullies.sample(n, i * 13.7, i * 7.1, 0.05, 0.03));
    }

    @Test
    void boundedAndDeterministic() {
        for (int i = 0; i < 2000; i++) {
            double x = i * 17.3, z = i * 5.9 - 3000;
            double v = Gullies.sample(n, x, z, 0.8, -0.4);
            assertTrue(v >= -1.3 && v <= 1.0, "value " + v);
            assertEquals(v, Gullies.sample(n, x, z, 0.8, -0.4));
        }
    }

    /** Stripes run downhill: values change far less along the gradient than across it. */
    @Test
    void stripesRunDownhill() {
        double gx = 0.7, gz = 0;
        double along = 0, across = 0;
        for (int i = 0; i < 400; i++) {
            double x = (i % 20) * 211.0, z = (i / 20) * 197.0;
            along += Math.abs(Gullies.sample(n, x + 4, z, gx, gz) - Gullies.sample(n, x, z, gx, gz));
            across += Math.abs(Gullies.sample(n, x, z + 4, gx, gz) - Gullies.sample(n, x, z, gx, gz));
        }
        assertTrue(across > 2 * along, "across " + across + " along " + along);
    }

    /** The side of a gully starts as a slope, not as a sheer drop from its edge (G4.1.1.3). */
    @Test
    void roundedEdges() {
        double steepest = 0;
        for (int z = 0; z < 40; z++) {
            double prev = Gullies.layer(n, 0, z * 97, 1, 0, Gullies.CELL_B, Gullies.SPACING_B, 7000);
            for (int x = 1; x < 2000; x++) {
                double v = Gullies.layer(n, x, z * 97, 1, 0, Gullies.CELL_B, Gullies.SPACING_B, 7000);
                steepest = Math.max(steepest, Math.abs(v - prev));
                prev = v;
            }
        }
        System.out.println("steepest gully side per block: " + steepest);
        assertTrue(steepest < 0.33, "a drop of " + steepest + " in one block");
    }

    /** Continuous: no jumps at cell lines. */
    @Test
    void noJumps() {
        double prev = Gullies.sample(n, 0, 33, 0.5, 0.5);
        for (int x = 1; x < 3000; x++) {
            double v = Gullies.sample(n, x, 33, 0.5, 0.5);
            assertTrue(Math.abs(v - prev) < 0.35, "jump at x=" + x);
            prev = v;
        }
    }

    @Test
    void steeperIsDeeper() {
        double lo = 0, hi = 0;
        for (int i = 0; i < 500; i++) {
            lo += Math.abs(Gullies.sample(n, i * 31.0, i * 11.0, 0.2, 0.0));
            hi += Math.abs(Gullies.sample(n, i * 31.0, i * 11.0, 0.9, 0.0));
        }
        assertTrue(hi > 1.5 * lo);
    }
}
