package com.earthterrain.weather.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class CloudMapTest {
    private static final int N = CloudMap.SIZE;

    private static CloudField field(double cover, double rain, double instab) {
        int c = CloudField.SIZE * CloudField.SIZE;
        byte[] cv = new byte[c], ra = new byte[c], in = new byte[c], ba = new byte[c];
        Arrays.fill(cv, (byte) Math.round(cover * 255));
        Arrays.fill(ra, (byte) Math.round(rain / 2 * 255));
        Arrays.fill(in, (byte) Math.round(instab / 20 * 255));
        Arrays.fill(ba, (byte) 50);
        int o = -CloudField.SIZE / 2 * CloudField.STEP;
        return new CloudField(o, o, 0, 0, cv, ra, in, ba);
    }

    private static short[] map(CloudMesher.State s) {
        short[] m = new short[N * N * 4];
        CloudMap.fill(s, m);
        return m;
    }

    private static float at(short[] m, int i, int j, int channel) {
        return Float.float16ToFloat(m[CloudMap.texel(i, j) + channel]);
    }

    @Test
    void holdsTheSameCloudsAsTheBlocks() {
        CloudField f = field(1, 1.2, 14);
        short[] m = map(new CloudMesher.State(f, 0, 0, 0, 0));
        CloudShape.Column c = new CloudShape.Column();
        CloudShape.Weather w = new CloudShape.Weather();
        int towers = 0;
        for (int j = -200; j < 200; j += 7) for (int i = -200; i < 200; i += 7) {
            f.at((i + 0.5) * 16, (j + 0.5) * 16, w);
            w.base = 0;
            CloudShape.column((i + 0.5) * 16, (j + 0.5) * 16, w, c);
            float low = at(m, i, j, 0), thick = at(m, i, j, 1), anvil = at(m, i, j, 2);
            assertEquals(c.top > c.bottom, thick > 0);
            if (c.top > c.bottom) assertEquals(c.bottom, low, CloudShape.SNAP);
            // Blocks raise a tower through the anvil to the anvil's top.
            if (c.top > c.bottom && c.anvilTop <= c.anvilBottom) assertEquals(c.top, low + thick, CloudShape.SNAP + 1);
            assertEquals(c.anvilTop > c.anvilBottom, anvil > CloudShape.SNAP / 2f, "anvil " + anvil);
            assertEquals(c.under, at(m, i, j, 3), 0.01);
            if (thick > 600) towers++;
        }
        assertTrue(towers > 50, "towers " + towers);
    }

    @Test
    void aColumnKeepsItsTexelWhenThePlayerMoves() {
        CloudField f = field(0.5, 0, 4);
        short[] here = map(new CloudMesher.State(f, 0, 0, 0, 0)), there = map(new CloudMesher.State(f, 640, -192, 0, 0));
        // Columns that are in reach of both places: the same texel holds the same cloud.
        for (int j = -240; j < 200; j += 3) for (int i = -200; i < 240; i += 3) for (int k = 0; k < 4; k++)
            assertEquals(at(here, i, j, k), at(there, i, j, k));
    }

    @Test
    void aClearSkyIsEmpty() {
        short[] m = new short[N * N * 4];
        assertEquals(0, CloudMap.fill(new CloudMesher.State(field(0, 0, 0), 0, 0, 0, 0), m));
        assertTrue(CloudMap.fill(new CloudMesher.State(field(0.5, 0, 4), 0, 0, 0, 0), m) > 12);
    }

    @Test
    void noiseTilesAndUsesItsRange() {
        byte[] b = CloudNoise.make();
        int n = CloudNoise.SIZE;
        assertEquals(n * n * n * 4, b.length);
        for (int c = 0; c < 4; c++) {
            int low = 255, high = 0;
            double step = 0, seam = 0;
            for (int z = 0; z < n; z++) for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                int v = b[((z * n + y) * n + x) * 4 + c] & 255, next = b[((z * n + y) * n + (x + 1) % n) * 4 + c] & 255;
                low = Math.min(low, v);
                high = Math.max(high, v);
                if (x == n - 1) seam += Math.abs(v - next);
                else step += Math.abs(v - next) / (n - 1.0);
            }
            assertTrue(high - low > 120, "channel " + c + " runs from " + low + " to " + high);
            assertTrue(seam < step * 1.5, "channel " + c + " has a seam: " + seam + " against " + step);
        }
    }
}
