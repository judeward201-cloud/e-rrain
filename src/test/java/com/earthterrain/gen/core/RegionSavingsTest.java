package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** The shortcuts of G5.2.11 give the same numbers to the last bit as the plain way. Whole regions: {@link RegionSpeed}. */
class RegionSavingsTest {
    private static final WorldNoise WN = new WorldNoise(8675309, GenSettings.DEFAULT);

    /** {@link Shelf#nearest} as it was: every distance by its own root. */
    private static void plain(int[] of, double[] width, int e) {
        for (int round = 0; round < 2; round++) for (int way = 0; way < 2; way++) {
            int s = way == 0 ? 1 : -1;
            for (int b = 0; b < e; b++) {
                int j = way == 0 ? b : e - 1 - b;
                for (int turn = 0; turn < 2; turn++) for (int a = 0; a < e; a++) {
                    int i = turn == way ? a : e - 1 - a, c = j * e + i, back = turn == way ? -1 : 1;
                    if (turn == 0) for (int di = -1; di <= 1; di++) take(of, width, e, c, i + di, j - s);
                    take(of, width, e, c, i + back, j);
                }
            }
        }
    }

    private static void take(int[] of, double[] width, int e, int c, int i, int j) {
        if (i < 0 || j < 0 || i >= e || j >= e) return;
        int o = of[j * e + i];
        if (o < 0 || o == of[c]) return;
        if (of[c] < 0 || cost(c, o, width, e) < cost(c, of[c], width, e)) of[c] = o;
    }

    private static double cost(int c, int o, double[] width, int e) {
        double d = Math.hypot(c % e - o % e, c / e - o / e);
        return width == null ? d : d / width[o];
    }

    @Test
    void nearestByTheSquares() {
        Random r = new Random(5);
        int e = 97;
        for (int k = 0; k < 40; k++) {
            int[] a = new int[e * e];
            double[] w = k % 2 == 0 ? null : new double[e * e];
            Arrays.fill(a, -1);
            for (int m = r.nextInt(k < 4 ? 1 : 300); m > 0; m--) {
                int c = r.nextInt(a.length);
                a[c] = c;
                if (w != null) w[c] = r.nextBoolean() ? 140 : 140 + 860 * r.nextDouble(); // many of one width, so many ties
            }
            int[] b = a.clone();
            plain(a, w, e);
            Shelf.nearest(b, w, e);
            assertArrayEquals(a, b, "round " + k);
        }
    }

    @Test
    void rockOfACell() {
        RockField a = new RockField(WN), b = new RockField(WN);
        Random r = new Random(6);
        for (int k = 0; k < 300; k++) {
            int cell = k % 3 == 0 ? 7 : 32, x = r.nextInt(-3000, 3000) * cell + cell / 2, z = r.nextInt(-3000, 3000) * cell + cell / 2;
            a.column(x, z);
            assertEquals(RockField.setting(WN, x, z).foothill(), b.cellColumn(x, z), 0.0);
            assertEquals(a.hardness(2), b.hardness(2), 0.0);
        }
    }

    @Test
    void sharedPoints() {
        int i0 = -21, j0 = 37, k = 40;
        float[] p = WN.air.points(i0, j0, k);
        for (int j = 0; j < k; j += 3) for (int i = 0; i < k; i++) {
            assertEquals((float) Terrain.heightAt(WN, WN.settings, (i0 + i) * 128.0, (j0 + j) * 128.0, 0), p[j * k + i], 0f);
        }
    }

    @Test
    void workArraysComeBackEmpty() {
        Scratch s = new Scratch(9);
        float[] f = s.floats();
        double[] d = s.doubles();
        int[] i = s.ints();
        boolean[] b = s.flags();
        assertNotSame(f, s.floats());
        Arrays.fill(f, 1);
        Arrays.fill(d, 1);
        Arrays.fill(i, 1);
        Arrays.fill(b, true);
        s.give(f);
        s.give(d);
        s.give(i);
        s.give(b);
        assertSame(f, s.floats());
        assertArrayEquals(new float[9], f);
        assertArrayEquals(new double[9], s.doubles());
        assertArrayEquals(new int[9], s.ints());
        assertArrayEquals(new boolean[9], s.flags());
    }
}
