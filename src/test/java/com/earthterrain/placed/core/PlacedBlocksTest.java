package com.earthterrain.placed.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.earthterrain.placed.core.PlacedBlocks.Origin;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PlacedBlocksTest {
    @Test
    void marksSurviveSavingAtEveryDensity() {
        PlacedBlocks p = new PlacedBlocks();
        p.watchFromStart();
        Random r = new Random(5);
        int[] sections = {-4, 0, 3, 118};
        double[] share = {0.002, 0.5, 1, 0.06};
        boolean[][] want = new boolean[4][4096];
        for (int s = 0; s < 4; s++) {
            for (int i = 0; i < 4096; i++) {
                want[s][i] = r.nextDouble() < share[s];
                p.set(i & 15, sections[s] * 16 + (i >> 8), i >> 4 & 15, want[s][i]);
            }
        }
        byte[] saved = p.toBytes();
        PlacedBlocks q = PlacedBlocks.fromBytes(saved);
        for (int s = 0; s < 4; s++) {
            for (int i = 0; i < 4096; i++) assertEquals(want[s][i], q.has(i & 15, sections[s] * 16 + (i >> 8), i >> 4 & 15));
        }
        assertTrue(q.watchedFromStart());
        assertEquals(p.count(), q.count());
        assertArrayEquals(saved, q.toBytes());
        assertTrue(saved.length < 2 + 4 * 3 + 2 * 512 + 60, "short lists and full sections are cheap: " + saved.length);
    }

    @Test
    void worldCoordinatesAndUnmarking() {
        PlacedBlocks p = new PlacedBlocks();
        assertTrue(p.isBlank());
        assertTrue(p.set(-1, -1, -17, true));
        assertFalse(p.set(-1, -1, -17, true));
        assertTrue(p.has(15, -1, 15));
        assertFalse(p.has(15, 15, 15));
        assertTrue(p.set(-1, -1, -17, false));
        assertTrue(p.isBlank(), "an emptied section is dropped");
        assertEquals(2, p.toBytes().length);
    }

    @Test
    void oldChunksDoNotClaimToKnow() {
        PlacedBlocks old = new PlacedBlocks();
        old.set(1, 70, 1, true);
        old = PlacedBlocks.fromBytes(old.toBytes());
        assertEquals(Origin.PLAYER, old.origin(1, 70, 1));
        assertEquals(Origin.UNKNOWN, old.origin(2, 70, 1));
        PlacedBlocks fresh = new PlacedBlocks();
        fresh.watchFromStart();
        assertEquals(Origin.NATURAL, PlacedBlocks.fromBytes(fresh.toBytes()).origin(2, 70, 1));
    }

    @Test
    void unreadableDataIsKeptAndProtects() {
        PlacedBlocks p = new PlacedBlocks();
        p.watchFromStart();
        for (int i = 0; i < 400; i++) p.set(i & 15, i >> 4, 3, true);
        byte[] good = p.toBytes(), later = good.clone();
        later[0] = 9;
        for (byte[] bad : new byte[][] {later, Arrays.copyOf(good, good.length - 1), {}, {1}, {1, 1, 0, 0, 7}, {1, 1, 0, 0, 0, 0, 1, 127, 127}, {1, 1, 0, 0, 0, 0, 1, -1, -1}}) {
            PlacedBlocks q = PlacedBlocks.fromBytes(bad);
            assertEquals(Origin.UNKNOWN, q.origin(0, 0, 3));
            q.watchFromStart();
            assertFalse(q.set(0, 0, 3, true));
            assertArrayEquals(bad, q.toBytes());
            assertFalse(q.isBlank());
        }
    }

    @Test
    void whatAChangeDoesToTheMark() {
        //                              marked placing same   empty  replaceable
        assertTrue(PlacedBlocks.after(false, true, false, false, true), "placed");
        assertFalse(PlacedBlocks.after(false, true, true, false, true), "one more layer on natural snow");
        assertFalse(PlacedBlocks.after(true, true, false, true, false), "a machine picks it up");
        assertFalse(PlacedBlocks.after(true, false, false, true, false), "broken, burnt or washed away");
        assertTrue(PlacedBlocks.after(true, false, true, false, false), "door opened");
        assertTrue(PlacedBlocks.after(true, false, false, false, false), "log stripped");
        assertFalse(PlacedBlocks.after(true, false, false, false, true), "gravel fell on placed grass");
        assertFalse(PlacedBlocks.after(false, false, false, false, true), "a tree grew");
    }
}
