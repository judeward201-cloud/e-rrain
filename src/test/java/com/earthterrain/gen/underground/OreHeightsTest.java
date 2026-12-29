package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

class OreHeightsTest {
    private final OreHeights h = new OreHeights(-512, 2032);

    @Test
    void fixedPointsLineUp() {
        assertEquals(-512, h.toWorld(-64), 1e-9);
        assertEquals(0, h.toWorld(0), 1e-9);
        assertEquals(63, h.toWorld(63), 1e-9);
        assertEquals(2032, h.toWorld(320), 1e-9);
        assertTrue(h.toWorld(-65) < -512);
        assertTrue(h.toWorld(321) > 2032);
    }

    @Test
    void vanillaLayersTileTheWorldWithoutGapsOrOverlap() {
        double sum = 0;
        for (int y = -64; y < 320; y++) {
            assertEquals(h.toWorld(y + 1), h.toWorld(y) + h.stretch(y), 1e-9, "layer " + y);
            assertTrue(h.pick(y, 0) >= -512 && h.pick(y, 0.999999) < 2032);
            sum += h.stretch(y);
        }
        assertEquals(2544, sum, 1e-6);
    }

    /** The thinning the placement does (keep = stretch / tries, over `tries` tries) gives the same amount per layer. */
    @Test
    void densityPerBlockStaysTheSame() {
        Random r = new Random(1);
        int tries = (int) Math.ceil(h.maxStretch());
        assertEquals(8, tries);
        int[] zones = new int[3];
        int n = 400_000;
        for (int i = 0; i < n * tries; i++) {
            int vy = -64 + r.nextInt(384);
            if (r.nextDouble() >= h.stretch(vy) / tries) continue;
            int y = h.pick(vy, r.nextDouble());
            zones[y < 0 ? 0 : y < 63 ? 1 : 2]++;
        }
        double per = n / 384.0;
        assertEquals(per, zones[0] / 512.0, per * 0.02);
        assertEquals(per, zones[1] / 63.0, per * 0.02);
        assertEquals(per, zones[2] / 1969.0, per * 0.02);
    }

    @Test
    void vanillaSizedWorldIsUnchanged() {
        OreHeights v = new OreHeights(-64, 320);
        for (int y = -64; y < 320; y++) assertEquals(y, v.pick(y, 0.5));
        assertEquals(1, v.maxStretch(), 1e-9);
    }
    /** A mod's own height picker, read in a vanilla-sized world: moved heights are fitted, amounts kept per rock. */
    @Test
    void guessedPickerMovesVanillaHeightsAndKeepsAmounts() {
        Random r = new Random(2);
        int tries = 8, n = 200_000;
        int deep = 0, high = 0;
        for (int i = 0; i < n * tries; i++) {
            int y = h.fitGuessed(tries, 1, 0, -32, r::nextDouble);
            if (y != OreHeights.DROP) { assertTrue(y >= -512 && y < 0, "deep " + y); deep++; }
            y = h.fitGuessed(tries, 1, 0, 200, r::nextDouble);
            if (y != OreHeights.DROP) { assertTrue(y >= 63 && y < 2032, "high " + y); high++; }
        }
        // one vanilla layer stands for 8 (deep) and ~7.66 (high) layers here, so that many veins land in them
        assertEquals(8.0, deep / (double) n, 0.05);
        assertEquals(h.stretch(200), high / (double) n, 0.05);
    }

    /** A filter (height unchanged) or a picker that already used this world's height is left alone, amount unchanged. */
    @Test
    void guessedFilterOrWorldHeightIsLeftAlone() {
        Random r = new Random(3);
        int tries = 8, n = 200_000, kept = 0, world = 0;
        for (int i = 0; i < n * tries; i++) {
            int y = h.fitGuessed(tries, 1, 40, 40, r::nextDouble);
            if (y != OreHeights.DROP) { assertEquals(40, y); kept++; }
            y = h.fitGuessed(tries, 1, 0, -400, r::nextDouble);
            if (y != OreHeights.DROP) { assertEquals(-400, y); world++; }
        }
        assertEquals(1.0, kept / (double) n, 0.02);
        assertEquals(1.0, world / (double) n, 0.02);
    }

    @Test
    void guessedKeepsRoomForRichness() {
        Random r = new Random(4);
        int kept = 0, n = 100_000;
        for (int i = 0; i < n * 16; i++) if (h.fitGuessed(16, 2, 10, 30, r::nextDouble) != OreHeights.DROP) kept++;
        assertEquals(2.0, kept / (double) n, 0.05);
    }
}
