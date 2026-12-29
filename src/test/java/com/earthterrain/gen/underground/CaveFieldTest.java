package com.earthterrain.gen.underground;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** G1.6.1.1: caves line up across chunks in any order, come in a sensible amount, and storeys are joined. */
class CaveFieldTest {
    private static final int MIN = -508, TOP = 300;

    @Test
    void chunksLineUpInAnyOrder() {
        for (int[] at : new int[][]{{0, 0}, {-8192 - 32, 8192 - 32}}) {
            CaveField.Mask whole = new CaveField(8675309L).fill(at[0], at[1], 64, MIN, TOP);
            CaveField shared = new CaveField(8675309L); // filled by many threads, as with C2ME
            CaveField.Mask[] parts = new CaveField.Mask[16];
            IntStream.range(0, 16).parallel().forEach(i -> {
                int p = (i * 7 + 3) % 16;
                // Each chunk has its own highest block, as in the game.
                parts[p] = shared.fill(at[0] + (p & 3) * 16, at[1] + (p >> 2) * 16, 16, MIN, TOP - p * 3);
            });
            int open = 0;
            for (int z = 0; z < 64; z++) for (int x = 0; x < 64; x++) {
                int p = (z >> 4) * 4 + (x >> 4);
                for (int y = MIN; y <= TOP - p * 3; y++) {
                    boolean w = whole.get(x, y, z);
                    if (w) open++;
                    if (w != parts[p].get(x & 15, y, z & 15)) assertEquals(w, !w, "block " + x + "," + y + "," + z);
                }
            }
            if (at[0] == 0) assertTrue(open > 10000, "no caves in the test area: " + open);
        }
    }

    @Test
    void sameSeedSameCaves() {
        assertArrayEquals(new CaveField(42).fill(1008, 1008, 16, MIN, TOP).bits, new CaveField(42).fill(1008, 1008, 16, MIN, TOP).bits);
    }

    /** Some land full of caves, some nearly without, and never a hollow world. */
    @Test
    void amountIsSensible() {
        for (long seed : new long[]{42, 8675309L, 7}) {
            CaveField f = new CaveField(seed);
            long open = 0;
            int few = 0, many = 0, n = 0;
            for (int z = -12; z < 12; z++) for (int x = -12; x < 12; x++) {
                long c = 0;
                for (long b : f.fill(x * 640, z * 640, 16, MIN, 60).bits) c += Long.bitCount(b);
                double share = c / (256.0 * 569);
                open += c;
                n++;
                if (share < 0.001) few++;
                if (share > 0.015) many++;
            }
            double share = open / (n * 256.0 * 569);
            assertTrue(share > 0.005 && share < 0.03, "seed " + seed + " open share " + share);
            assertTrue(few > n / 10 && many > n / 10, "seed " + seed + " few " + few + " many " + many + " of " + n);
        }
    }

    /** In a cave province one connected system reaches from one storey into the next. */
    @Test
    void shaftsJoinStoreys() {
        int s = 256, h = TOP - MIN + 1;
        CaveField.Mask m = new CaveField(8675309L).fill(0, 0, s, MIN, TOP);
        boolean[] seen = new boolean[s * s * h];
        int tallest = 0;
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] || (m.bits[i >> 6] >>> (i & 63) & 1) == 0) continue;
            int lo = h, hi = 0;
            ArrayDeque<Integer> todo = new ArrayDeque<>();
            todo.add(i);
            seen[i] = true;
            while (!todo.isEmpty()) {
                int c = todo.poll(), x = c % s, z = c / s % s, y = c / s / s;
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
                int[][] nb = {{x - 1, y, z}, {x + 1, y, z}, {x, y - 1, z}, {x, y + 1, z}, {x, y, z - 1}, {x, y, z + 1}};
                for (int[] o : nb) {
                    if (o[0] < 0 || o[0] >= s || o[2] < 0 || o[2] >= s || !m.get(o[0], MIN + o[1], o[2])) continue;
                    int j = (o[1] * s + o[2]) * s + o[0];
                    if (!seen[j]) { seen[j] = true; todo.add(j); }
                }
            }
            tallest = Math.max(tallest, hi - lo);
        }
        assertTrue(tallest > CaveField.STOREY, "tallest cave system " + tallest);
    }
}
