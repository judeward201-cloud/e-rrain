package com.earthterrain.client.falls;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class FallsTest {
    private static List<Falls.Column> chunk(int cx, int cz, Falls.Foot foot, int[]... runs) { // x, z, top, bottom
        Falls.ChunkColumns c = new Falls.ChunkColumns(cx, cz, foot);
        for (int y = 100; y >= -100; y--) for (int[] r : runs) if (y <= r[2] && y >= r[3]) c.falling(r[0], y, r[1]);
        return c.finish();
    }

    private static List<Falls.Column> wall(int x0, int width, int z, int top, int bottom) {
        List<Falls.Column> l = new ArrayList<>();
        for (int x = x0; x < x0 + width; x++) l.add(new Falls.Column(x, z, top, bottom));
        return l;
    }

    @Test
    void findsColumnsInWorldCoordinates() {
        assertEquals(List.of(new Falls.Column(-13, 37, 40, 21)), chunk(-1, 2, (x, y, z) -> y == 20, new int[] {3, 5, 40, 21}));
    }

    @Test
    void lowStepsAndWaterStillFallingAreNoFalls() {
        assertTrue(chunk(0, 0, (x, y, z) -> true, new int[] {3, 5, 10, 9}).isEmpty(), "a 3-block step is a rapid");
        assertEquals(1, chunk(0, 0, (x, y, z) -> true, new int[] {3, 5, 10, 8}).size());
        assertTrue(chunk(0, 0, (x, y, z) -> false, new int[] {3, 5, 40, 21}).isEmpty(), "ends in the air");
    }

    @Test
    void twoFallsAboveEachOtherInOneColumn() {
        List<Falls.Column> c = chunk(0, 0, (x, y, z) -> true, new int[] {3, 5, 60, 50}, new int[] {3, 5, 40, 21});
        assertEquals(2, c.size());
        assertEquals(2, Falls.group(c).size());
    }

    @Test
    void groupsOneFallAcrossAChunkBorderInAnyOrder() {
        List<Falls.Column> c = wall(12, 8, 5, 40, 21); // x 12..19
        c.add(new Falls.Column(11, 7, 40, 22)); // horseshoe: a little forward, foot a block higher
        for (int seed = 0; seed < 5; seed++) {
            Collections.shuffle(c, new Random(seed));
            List<Falls.Fall> f = Falls.group(c);
            assertEquals(1, f.size());
            assertEquals(9, f.get(0).width());
            assertEquals(21, f.get(0).height());
            assertEquals(21, f.get(0).y());
            assertEquals(9, f.get(0).columns().size());
        }
    }

    @Test
    void separateFallsStaySeparate() {
        List<Falls.Column> c = wall(0, 4, 0, 40, 21);
        c.addAll(wall(8, 4, 0, 40, 21));   // 4 blocks of rock between
        c.addAll(wall(0, 4, 2, 20, 10));   // the next step of a staircase, right below
        assertEquals(3, Falls.group(c).size());
    }

    @Test
    void hugeAmountsAreCapped() {
        List<Falls.Column> c = new ArrayList<>();
        for (int z = 0; z < 100; z++) c.addAll(wall(0, 100, z, 40, 21));
        assertEquals(Falls.MAX_COLUMNS, Falls.group(c).stream().mapToInt(f -> f.columns().size()).sum());
    }

    @Test
    void strongerWithHeightAndWidth() {
        for (int h = Falls.MIN_HEIGHT; h < 80; h++) for (int w = 1; w < 40; w++) {
            double s = Falls.strength(h, w);
            assertTrue(s > 0 && s < 1);
            assertTrue(Falls.strength(h + 1, w) > s && Falls.strength(h, w + 1) > s);
        }
        double small = Falls.strength(5, 3), big = Falls.strength(25, 8);
        assertEquals(0.2, small, 0.05);
        assertEquals(0.8, big, 0.05);
        assertTrue(Falls.soundRange(small) < 40, "a splash heard nearby");
        assertTrue(Falls.soundRange(big) > 140, "heard long before it is seen");
        assertTrue(Falls.soundRange(1) <= Falls.MAX_RANGE);
        assertTrue(Falls.pitch(big) < Falls.pitch(small));
        assertTrue(Falls.mistRate(big, 10) > 3 * Falls.mistRate(small, 10));
    }

    /** G1.9.15.2.5: a giant fall costs no more puffs than any big one; they are larger instead. */
    @Test
    void giantFallsHaveLargerPuffsNotMore() {
        assertTrue(Falls.mistRate(Falls.strength(69, 110), 0) <= 8);
        assertEquals(1, Falls.mistSize(9));
        assertTrue(Falls.mistSize(110) > 2 && Falls.mistSize(4000) <= 3);
        assertTrue(Falls.soundRange(Falls.strength(69, 110)) <= Falls.MAX_RANGE);
    }

    @Test
    void fadesWithDistanceWithoutSteps() {
        for (double s : new double[] {0.1, 0.5, 0.95}) {
            double v = Falls.volume(s, 0), m = Falls.mistRate(s, 0);
            assertTrue(v <= 1);
            for (double d = 0.5; d < 250; d += 0.5) {
                double v1 = Falls.volume(s, d), m1 = Falls.mistRate(s, d);
                assertTrue(v1 <= v && v - v1 < 0.03 && m1 <= m && m - m1 < 0.1, "at " + d);
                v = v1;
                m = m1;
            }
            assertEquals(0, v);
            assertEquals(0, m);
        }
    }

    @Test
    void distanceIsFromTheWatersEdge() {
        Falls.Fall f = Falls.group(wall(0, 10, 0, 40, 21)).get(0);
        assertEquals(0, f.distance(9, 21, 0.5));
        assertEquals(15, f.distance(5, 21, 20.5), 1e-9);
    }

    @Test
    void stereoIsMixedToOneChannel() {
        ByteBuffer in = ByteBuffer.allocateDirect(12).order(ByteOrder.nativeOrder());
        for (int v : new int[] {100, 200, 30000, 30000, -30000, -30000}) in.putShort((short) v);
        ByteBuffer out = FallSound.Mono.mix(in.flip());
        assertEquals(6, out.remaining());
        assertEquals(300, out.getShort());
        assertEquals(32767, out.getShort());
        assertEquals(-32768, out.getShort());
    }
}
