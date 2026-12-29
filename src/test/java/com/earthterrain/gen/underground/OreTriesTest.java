package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** G1.6.1.9: fewer tries, but as much ore at every height as with the fixed 16 tries before. */
class OreTriesTest {
    private static final int BANDS = 20, BAND = 128;
    private final OreHeights h = new OreHeights(-512, 2032);

    /** {lowest, highest vanilla height, 1 = triangle}: vanilla's kinds of ore range. */
    private static final int[][] RANGES = {{-64, 0, 0}, {0, 62, 0}, {-24, 56, 1}, {-16, 112, 1}, {80, 319, 1}, {136, 319, 0}, {-64, 319, 0}};

    private static int vanilla(int[] range, Random r) {
        int w = range[1] - range[0] + 1;
        return range[0] + (range[2] == 1 ? (r.nextInt(w) + r.nextInt(w)) / 2 : r.nextInt(w));
    }

    /** Factor of the rock at a height: rich and poor in turn, as beds are. */
    private static double rock(int y, double min, double max) {
        return Math.floorMod(y, 160) < 60 ? max : min;
    }

    /** Veins per 128-block band under ground this high, tried as before: 16 times, every rock looked at. */
    private int[] before(int[] range, double min, double max, int ground, int veins, Random r) {
        int[] out = new int[BANDS];
        for (int i = 0; i < veins * 16; i++) {
            int v = vanilla(range, r);
            if (r.nextDouble() >= h.stretch(v) * 2 / 16) continue;
            int y = h.pick(v, r.nextDouble());
            if (y > ground + 16 || r.nextDouble() * 2 >= rock(y, min, max)) continue;
            out[(y + 512) / BAND]++;
        }
        return out;
    }

    private int[] now(int[] range, double min, double max, int ground, int veins, Random r) {
        int[] out = new int[BANDS];
        OreTries t = new OreTries(h, max, range[0], range[1]);
        if (!t.reaches(ground)) return out;
        for (int i = 0; i < veins * t.n; i++) {
            int y = t.height(vanilla(range, r), r::nextDouble);
            if (y == OreHeights.DROP || y > ground + OreTries.ABOVE_GROUND) continue;
            if (OreTries.stays(min, max, () -> rock(y, min, max), r::nextDouble)) out[(y + 512) / BAND]++;
        }
        return out;
    }

    /** Within 3% of all of the ore's veins in total, and within 4 standard deviations (at least 3%) in every band. */
    @Test
    void amountsPerHeightAreUnchanged() {
        int veins = 60_000;
        for (int[] range : RANGES) for (double[] f : new double[][] {{1, 1}, {0.6, 2}, {0.51, 1.47}}) for (int ground : new int[] {70, 400, 1500}) {
            String what = range[0] + ".." + range[1] + " factors " + f[0] + ".." + f[1] + " ground " + ground;
            int[] a = before(range, f[0], f[1], ground, veins, new Random(1)), b = now(range, f[0], f[1], ground, veins, new Random(2));
            long sa = 0, sb = 0;
            for (int i = 0; i < BANDS; i++) {
                sa += a[i];
                sb += b[i];
                assertEquals(a[i], b[i], Math.max(0.03 * a[i], 4 * Math.sqrt(a[i] + b[i])), what + " band " + (i * BAND - 512));
            }
            assertEquals(sa, sb, Math.max(0.03 * sa, 4 * Math.sqrt(sa + sb)), what);
        }
    }

    @Test
    void onlyAsManyTriesAsNeeded() {
        assertEquals(8, new OreTries(h, 1, -64, 0).n);
        assertEquals(16, new OreTries(h, 2, -64, 0).n);
        assertEquals(1, new OreTries(h, 1, 0, 62).n);
        assertEquals(8, new OreTries(h, 1, 0, 200).n);
        assertFalse(new OreTries(h, 2, 136, 319).reaches(100));
        assertTrue(new OreTries(h, 2, 136, 319).reaches(700));
        assertTrue(new OreTries(h, 2, -64, 0).reaches(-60));
    }

    @Test
    void boundsOfEveryKindHold() {
        for (OreKind k : OreKind.values()) for (int rock = 0; rock < 6; rock++) {
            assertTrue(k.factor(rock) >= k.poor() - 1e-12 && k.factor(rock) <= k.rich() + 1e-12, k + " in rock " + rock);
        }
    }
}
