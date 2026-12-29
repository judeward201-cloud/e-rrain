package com.earthterrain.gen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The shortcuts of G1.5.5.35 and G5.2.6 give what the plain way gives. Whole maps: {@link LoadCheck}. */
class HelpersTest {
    @Test
    void everyRowOnceAlsoWithManyCallersAtOnce() {
        IntStream.range(0, 64).parallel().forEach(caller -> {
            int n = 1 + caller * 5;
            AtomicIntegerArray seen = new AtomicIntegerArray(n);
            Helpers.rows(n, seen::incrementAndGet);
            for (int j = 0; j < n; j++) assertEquals(1, seen.get(j), "row " + j + " of " + n);
        });
        Helpers.rows(0, j -> { throw new AssertionError(); });
    }

    @Test
    void aFailingRowReachesTheCaller() {
        assertThrows(IllegalStateException.class, () -> Helpers.rows(50, j -> { if (j == 20) throw new ArithmeticException(); }));
    }

    @Test
    void heapGivesLowestKeyThenLowestValue() {
        Random r = new Random(1);
        Drainage.MinHeap heap = new Drainage.MinHeap(5000);
        float[] key = new float[5000];
        for (int v = 0; v < key.length; v++) heap.push(key[v] = v % 7 == 0 ? -0f : (r.nextInt(400) - 200) / 8f, v);
        int last = -1;
        for (int k = 0; k < key.length; k++) {
            int v = heap.pop();
            assertTrue(last < 0 || key[last] < key[v] || key[last] == key[v] && last < v, last + " before " + v);
            last = v;
        }
        assertTrue(heap.isEmpty());
    }

    @Test
    void beltsWithoutDirectionsAreTheSame() {
        Plates plates = new WorldNoise(777, GenSettings.DEFAULT).plates;
        Random r = new Random(2);
        for (int k = 0; k < 20_000; k++) {
            double x = 200 * r.nextDouble() - 100, y = 200 * r.nextDouble() - 100;
            Plates.Sample a = plates.at(x, y), b = plates.belts(x, y);
            assertEquals(a.core(), b.core(), 0);
            assertEquals(a.foothill(), b.foothill(), 0);
            assertEquals(a.sideCore(), b.sideCore(), 0);
            assertEquals(a.sideFoot(), b.sideFoot(), 0);
        }
    }
}
